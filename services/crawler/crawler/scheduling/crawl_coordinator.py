import logging
import multiprocessing
import os
import sys
import time
from typing import Any, Dict, List, Optional
from uuid import UUID

from scrapy.crawler import CrawlerProcess
from scrapy.utils.project import get_project_settings

from config.settings import settings as app_settings
from crawler.database.checkpoint_repository import CheckpointRepository
from crawler.database.publisher_repository import PublisherRepository
from crawler.policies.policy_engine import PolicyEligibility, SourcePolicyEngine
from crawler.policies.publisher_config import (
    PublisherCrawlConfig,
    get_publisher_config,
    load_publisher_configs,
)
from crawler.policies.robots_checker import RobotsChecker
from crawler.spiders.listing_spider import NewsListingSpider
from crawler.spiders.sitemap_spider import NewsSitemapSpider

logger = logging.getLogger(__name__)


def _run_spider_process(
    spider_cls,
    pub_config_dict: Dict[str, Any],
    stats_queue: multiprocessing.Queue,
    custom_overrides: Optional[Dict[str, Any]] = None
):
    """
    Isolated worker process executing a Scrapy crawl to allow clean Twisted reactor lifecycle.
    """
    try:
        # Reconstruct PublisherCrawlConfig in worker process
        pub_config = PublisherCrawlConfig(**pub_config_dict)

        # Set environment variable so scrapy finds project settings
        os.environ["SCRAPY_SETTINGS_MODULE"] = "config.scrapy_settings"
        scrapy_settings = get_project_settings()

        # Apply publisher-specific politeness
        scrapy_settings.set("DOWNLOAD_DELAY", max(pub_config.crawl_delay, 1.0))
        scrapy_settings.set("AUTOTHROTTLE_TARGET_CONCURRENCY", 1.0)

        if custom_overrides:
            for k, v in custom_overrides.items():
                scrapy_settings.set(k, v)

        process = CrawlerProcess(scrapy_settings)
        process.crawl(spider_cls, publisher_config=pub_config)
        crawler = list(process.crawlers)[0]
        process.start()  # Blocks until crawl concludes

        stats = crawler.stats.get_stats()
        # Convert non-serializable stats (datetime, etc.) to primitive types
        clean_stats = {}
        for k, v in stats.items():
            if isinstance(v, (int, float, str, bool)):
                clean_stats[k] = v
            else:
                clean_stats[k] = str(v)

        stats_queue.put({"success": True, "stats": clean_stats, "error": None})
    except Exception as e:
        logger.exception(f"Exception during crawler execution: {e}")
        stats_queue.put({"success": False, "stats": {}, "error": str(e)})


class CrawlCoordinator:
    """
    Orchestrates policy compliance, source identity verification,
    isolated spider execution, and database run metrics recording.
    """

    def __init__(self):
        self.pub_repo = PublisherRepository()
        self.checkpoint_repo = CheckpointRepository()
        self.policy_engine = SourcePolicyEngine()
        self.robots_checker = RobotsChecker()

    def run_publisher_crawl(
        self,
        domain_or_name: str,
        execution_mode: str = "SINGLE_PUBLISHER",
        max_articles: Optional[int] = None,
        max_duration_seconds: Optional[int] = None
    ) -> Dict[str, Any]:
        """
        Executes an audited crawl for a single publisher.
        """
        start_time = time.time()
        timeout = max_duration_seconds or app_settings.max_crawl_duration_seconds

        # 1. Resolve publisher config from YAML
        pub_config = get_publisher_config(domain_or_name)
        if not pub_config:
            return {
                "success": False,
                "error": f"No crawl configuration found for publisher: '{domain_or_name}'",
                "articles_persisted": 0,
            }

        # Override max articles if requested
        if max_articles is not None:
            pub_config.max_articles_per_run = max_articles

        # 2. Check Database Registry & Register/Resolve Web Source
        db_pub = self.pub_repo.get_publisher_by_domain(pub_config.canonical_domain)
        if db_pub:
            if not db_pub.get("active", True):
                return {
                    "success": False,
                    "error": f"Publisher '{pub_config.canonical_domain}' is disabled in registry.",
                    "articles_persisted": 0,
                }
            pub_config.publisher_id = db_pub["id"]
            # Ensure PERMITTED_HTML source exists (prefer listing_urls over deprecated sitemaps when available)
            start_url = (
                pub_config.listing_urls[0]
                if pub_config.listing_urls
                else (pub_config.sitemap_urls[0] if pub_config.sitemap_urls else f"https://{pub_config.canonical_domain}/")
            )
            source_id = self.pub_repo.get_or_create_web_source(
                publisher_id=db_pub["id"],
                domain=pub_config.canonical_domain,
                start_url=start_url,
                source_name=f"{pub_config.publisher_name} Web Crawl"
            )
            pub_config.source_id = source_id

        # 3. Policy & Compliance Evaluation
        policy_eval = self.policy_engine.evaluate_publisher(
            domain=pub_config.canonical_domain,
            terms_url=db_pub.get("terms_url") if db_pub else None
        )
        if policy_eval["status"] in (PolicyEligibility.RESTRICTED, PolicyEligibility.DISABLED):
            logger.warning(
                f"Publisher {pub_config.canonical_domain} rejected by policy engine: "
                f"{policy_eval['rationale']}"
            )
            return {
                "success": False,
                "error": f"Policy rejection: {policy_eval['rationale']}",
                "articles_persisted": 0,
            }

        # 4. Start Run in Checkpoint Repository
        run_id = self.checkpoint_repo.start_run(
            worker_id=f"crawler-{os.getpid()}",
            execution_mode=execution_mode,
            sources_due=1
        )

        # 5. Determine Spider Type & Execute (with listing fallback if sitemap discovers 0 articles)
        primary_spider = NewsSitemapSpider if pub_config.sitemap_urls else NewsListingSpider
        result, timed_out = self._execute_spider_process(primary_spider, pub_config, timeout)

        if timed_out:
            self._record_run_completion(
                run_id=run_id,
                source_id=pub_config.source_id,
                status="FAILED",
                discovered=0,
                accepted=0,
                duplicate=0,
                error="Crawl exceeded duration timeout"
            )
            return {
                "success": False,
                "error": "Crawl duration timeout exceeded",
                "articles_persisted": 0,
            }

        stats = result.get("stats", {})
        if (
            primary_spider is NewsSitemapSpider
            and stats.get("crawler/articles_discovered", 0) == 0
            and pub_config.listing_urls
        ):
            remaining = int(timeout - (time.time() - start_time))
            if remaining >= 15:
                logger.info(
                    f"[{pub_config.canonical_domain}] Sitemap yielded 0 articles; falling back to NewsListingSpider with {remaining}s budget."
                )
                fallback_res, fb_timed_out = self._execute_spider_process(NewsListingSpider, pub_config, remaining)
                if not fb_timed_out and fallback_res.get("stats"):
                    result = fallback_res
                    stats = fallback_res.get("stats", {})

        discovered = stats.get("crawler/articles_discovered", 0)
        accepted = stats.get("crawler/articles_persisted", 0)
        dup_session = stats.get("crawler/articles_duplicate_session", 0)
        dup_url = stats.get("crawler/articles_duplicate_db_url", 0)
        dup_fp = stats.get("crawler/articles_duplicate_db_fingerprint", 0)
        dup_conflict = stats.get("crawler/articles_duplicate_db_conflict", 0)
        duplicates = dup_session + dup_url + dup_fp + dup_conflict

        run_status = "COMPLETED" if result["success"] else "FAILED"
        err_msg = result.get("error")

        # 7. Finalize Run & Metrics in DB
        self._record_run_completion(
            run_id=run_id,
            source_id=pub_config.source_id,
            status=run_status,
            discovered=discovered,
            accepted=accepted,
            duplicate=duplicates,
            error=err_msg
        )

        duration_sec = round(time.time() - start_time, 2)
        logger.info(
            f"Crawl completed for {pub_config.canonical_domain} in {duration_sec}s: "
            f"discovered={discovered}, persisted={accepted}, duplicates={duplicates}"
        )

        return {
            "success": result["success"],
            "publisher": pub_config.canonical_domain,
            "run_id": str(run_id) if run_id else None,
            "articles_discovered": discovered,
            "articles_persisted": accepted,
            "articles_duplicate": duplicates,
            "duration_seconds": duration_sec,
            "stats": stats,
            "error": err_msg,
        }

    def _execute_spider_process(
        self,
        spider_cls,
        pub_config: PublisherCrawlConfig,
        timeout: int
    ) -> tuple[Dict[str, Any], bool]:
        """Spawns an isolated Scrapy process cleanly bounded by timeout seconds."""
        stats_queue = multiprocessing.Queue()
        p = multiprocessing.Process(
            target=_run_spider_process,
            args=(spider_cls, pub_config.model_dump(), stats_queue)
        )
        p.start()
        p.join(timeout=timeout)

        if p.is_alive():
            logger.warning(f"Crawl for {pub_config.canonical_domain} exceeded timeout of {timeout}s. Terminating.")
            p.terminate()
            p.join(timeout=5)
            if p.is_alive():
                p.kill()
            return {"success": False, "stats": {}, "error": "Crawl duration timeout exceeded"}, True

        result = stats_queue.get() if not stats_queue.empty() else {"success": False, "stats": {}, "error": "No stats returned"}
        return result, False

    def run_all_eligible(
        self,
        max_articles_per_publisher: Optional[int] = None,
        max_duration_seconds: Optional[int] = None
    ) -> List[Dict[str, Any]]:
        """
        Runs crawls sequentially across all enabled non-test publishers defined in YAML configuration.

        The whole batch shares one wall-clock budget so a single publisher can never consume the
        entire CI stage. The ``--timeout`` CLI argument (or
        EARTHPULSE_CRAWLER_MAX_CRAWL_DURATION_SECONDS) bounds the total batch runtime.
        """
        configs = load_publisher_configs()
        total_budget = (
            max_duration_seconds
            if max_duration_seconds is not None
            else app_settings.max_crawl_duration_seconds
        )
        deadline = time.time() + total_budget
        results = []
        for pub_cfg in configs:
            if not pub_cfg.enabled:
                continue
            domain = pub_cfg.canonical_domain.lower()
            if domain.endswith(".example.com") or domain in ("localhost", "127.0.0.1"):
                continue

            remaining = int(deadline - time.time())
            if remaining < 10:
                logger.warning(
                    f"Skipping {domain}: batch duration budget of {total_budget}s exhausted."
                )
                results.append({
                    "success": False,
                    "publisher": domain,
                    "error": "Batch duration budget exhausted before crawl",
                    "articles_persisted": 0,
                })
                continue

            try:
                res = self.run_publisher_crawl(
                    domain_or_name=pub_config_target(pub_cfg),
                    execution_mode="SCHEDULED_BATCH",
                    max_articles=max_articles_per_publisher,
                    max_duration_seconds=remaining
                )
            except Exception as exc:
                logger.error(f"Unhandled exception crawling {domain}: {exc}", exc_info=True)
                res = {"success": False, "publisher": domain, "error": str(exc), "articles_persisted": 0}
            results.append(res)
        return results

    def _record_run_completion(
        self,
        run_id: Optional[UUID],
        source_id: Optional[UUID],
        status: str,
        discovered: int,
        accepted: int,
        duplicate: int,
        error: Optional[str] = None
    ):
        if run_id:
            self.checkpoint_repo.finish_run(
                run_id=run_id,
                status=status,
                sources_attempted=1,
                sources_succeeded=1 if status == "COMPLETED" else 0,
                sources_failed=0 if status == "COMPLETED" else 1,
                articles_discovered=discovered,
                articles_accepted=accepted,
                articles_duplicate=duplicate,
                error_summary=error
            )
        if source_id:
            if status == "COMPLETED":
                self.pub_repo.update_source_crawl_success(
                    source_id=source_id,
                    article_count=accepted,
                    duration_ms=0
                )
            else:
                self.pub_repo.update_source_crawl_failure(
                    source_id=source_id
                )


def pub_config_target(cfg: PublisherCrawlConfig) -> str:
    return cfg.canonical_domain
