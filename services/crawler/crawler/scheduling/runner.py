import argparse
import json
import logging
import sys
from crawler.scheduling.crawl_coordinator import CrawlCoordinator

# Setup logging
logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s"
)
logger = logging.getLogger("crawler.runner")


def main():
    parser = argparse.ArgumentParser(
        description="EARTHPULSE Phase 13K - Production News Crawler Runner"
    )
    parser.add_argument(
        "--mode",
        choices=["SINGLE", "ALL"],
        default="SINGLE",
        help="Crawl mode: SINGLE for one publisher, ALL for all enabled publishers"
    )
    parser.add_argument(
        "--publisher", "-p",
        type=str,
        default="thehindu.com",
        help="Target publisher domain or name (for SINGLE mode)"
    )
    parser.add_argument(
        "--max-articles", "-m",
        type=int,
        default=None,
        help="Max articles to extract and persist per publisher"
    )
    parser.add_argument(
        "--timeout", "-t",
        type=int,
        default=None,
        help="Maximum crawl duration in seconds"
    )

    args = parser.parse_args()

    coordinator = CrawlCoordinator()

    if args.mode == "SINGLE":
        logger.info(f"Initiating single publisher crawl for '{args.publisher}'...")
        result = coordinator.run_publisher_crawl(
            domain_or_name=args.publisher,
            execution_mode="CLI_RUNNER_SINGLE",
            max_articles=args.max_articles,
            max_duration_seconds=args.timeout
        )
        print("\n" + "=" * 60)
        print("CRAWL EXECUTION SUMMARY")
        print("=" * 60)
        print(json.dumps(result, indent=2))
        print("=" * 60)
        sys.exit(0 if result.get("success") else 1)
    else:
        logger.info("Initiating batch crawl across all enabled publishers...")
        results = coordinator.run_all_eligible(
            max_articles_per_publisher=args.max_articles,
            max_duration_seconds=args.timeout
        )
        print("\n" + "=" * 60)
        print(f"BATCH CRAWL COMPLETED ({len(results)} publishers)")
        print("=" * 60)
        print(json.dumps(results, indent=2))
        print("=" * 60)
        all_ok = all(r.get("success") for r in results)
        sys.exit(0 if all_ok else 1)


if __name__ == "__main__":
    main()
