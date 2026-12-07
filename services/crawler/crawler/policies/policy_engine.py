import logging
from datetime import datetime, timezone
from enum import Enum
from typing import Any, Dict, Optional
from pydantic import BaseModel
from crawler.policies.publisher_config import PublisherCrawlConfig
from crawler.policies.robots_checker import RobotsChecker

logger = logging.getLogger(__name__)


class PolicyEligibility(str, Enum):
    ALLOWED = "ALLOWED"
    RESTRICTED = "RESTRICTED"
    UNCERTAIN = "UNCERTAIN"
    TEMPORARILY_UNAVAILABLE = "TEMPORARILY_UNAVAILABLE"
    DISABLED = "DISABLED"


class PolicyDecision(BaseModel):
    status: PolicyEligibility
    is_permitted: bool
    rationale: str
    crawl_delay: Optional[float] = None


class SourcePolicyEngine:
    """
    Production policy compliance evaluator replicating Phase 13G publisher policy model.
    Checks publisher active status, legal terms, source cooldowns, and robots.txt directives.
    """

    def __init__(self, robots_checker: Optional[RobotsChecker] = None):
        self.robots_checker = robots_checker or RobotsChecker()

    def evaluate_publisher(
        self,
        domain: str,
        terms_url: Optional[str] = None,
        user_agent: str = "EarthPulseBot"
    ) -> Dict[str, Any]:
        """
        High-level publisher domain evaluation checking domain terms, paywall risks,
        and root robots.txt access permissions.
        """
        clean_domain = domain.lower().removeprefix("www.").strip()

        # Known high-friction paywalled / anti-automation domains requiring explicit agreements
        restricted_domains = {
            "reuters.com": "Enforces strict commercial paywall and anti-bot terms",
            "bloomberg.com": "Enforces strict financial data licensing and subscriber paywall",
            "ft.com": "Requires commercial syndication license",
            "wsj.com": "Requires Dow Jones licensing agreement",
        }

        if clean_domain in restricted_domains:
            return {
                "status": PolicyEligibility.RESTRICTED,
                "is_permitted": False,
                "rationale": restricted_domains[clean_domain],
                "crawl_delay": 5.0,
            }

        # Check robots.txt permissions
        url = f"https://{clean_domain}/"
        allowed = self.robots_checker.is_allowed(user_agent, url)
        if not allowed:
            return {
                "status": PolicyEligibility.RESTRICTED,
                "is_permitted": False,
                "rationale": f"Publisher robots.txt on {clean_domain} disallows bot indexing",
                "crawl_delay": None,
            }

        delay = self.robots_checker.get_crawl_delay(user_agent, url) or 3.0
        return {
            "status": PolicyEligibility.ALLOWED,
            "is_permitted": True,
            "rationale": f"Publisher policy and robots.txt permit polite automated indexing for {clean_domain}",
            "crawl_delay": delay,
        }

    def evaluate_publisher_source(
        self,
        config: PublisherCrawlConfig,
        user_agent: str,
        target_url: Optional[str] = None,
        cooldown_until: Optional[datetime] = None,
        db_eligibility: Optional[str] = None,
        db_active: bool = True
    ) -> PolicyDecision:
        """
        Evaluates whether a publisher and source are eligible for automated crawling.
        """
        # 1. Check administrative enablement
        if not config.enabled or not db_active:
            return PolicyDecision(
                status=PolicyEligibility.DISABLED,
                is_permitted=False,
                rationale="Publisher or source is administratively disabled"
            )

        # 2. Check cooldown / backoff window
        if cooldown_until:
            now = datetime.now(timezone.utc)
            if cooldown_until.tzinfo is None:
                cooldown_until = cooldown_until.replace(tzinfo=timezone.utc)
            if now < cooldown_until:
                return PolicyDecision(
                    status=PolicyEligibility.TEMPORARILY_UNAVAILABLE,
                    is_permitted=False,
                    rationale=f"Source is in cooldown until {cooldown_until.isoformat()}"
                )

        # 3. Check database registry eligibility if specified
        if db_eligibility:
            norm_elig = db_eligibility.upper()
            if norm_elig in (PolicyEligibility.DISABLED.value, "DISABLED"):
                return PolicyDecision(
                    status=PolicyEligibility.DISABLED,
                    is_permitted=False,
                    rationale="Registry policy status is DISABLED"
                )
            if norm_elig in (PolicyEligibility.RESTRICTED.value, "RESTRICTED"):
                return PolicyDecision(
                    status=PolicyEligibility.RESTRICTED,
                    is_permitted=False,
                    rationale="Registry policy explicitly prohibits automated collection"
                )
            if norm_elig in (PolicyEligibility.UNCERTAIN.value, "UNCERTAIN"):
                return PolicyDecision(
                    status=PolicyEligibility.UNCERTAIN,
                    is_permitted=False,
                    rationale="Insufficient evidence in registry to establish crawling permission"
                )

        # 4. Check robots.txt directives if URL provided
        effective_delay = config.crawl_delay
        if target_url:
            allowed = self.robots_checker.is_allowed(user_agent, target_url)
            if not allowed:
                return PolicyDecision(
                    status=PolicyEligibility.RESTRICTED,
                    is_permitted=False,
                    rationale=f"Target URL '{target_url}' is disallowed by publisher robots.txt"
                )

            robots_delay = self.robots_checker.get_crawl_delay(user_agent, target_url)
            if robots_delay and robots_delay > effective_delay:
                effective_delay = robots_delay

        return PolicyDecision(
            status=PolicyEligibility.ALLOWED,
            is_permitted=True,
            rationale="Publisher policy and robots.txt permit polite automated crawling",
            crawl_delay=effective_delay
        )
