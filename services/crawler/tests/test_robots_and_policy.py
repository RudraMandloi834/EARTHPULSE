from crawler.policies.policy_engine import PolicyEligibility, SourcePolicyEngine
from crawler.policies.robots_checker import RobotsChecker


def test_robots_checker_disallow_rules():
    robots_txt = """
    User-agent: *
    Disallow: /admin/
    Disallow: /private/
    Crawl-delay: 5

    User-agent: EarthPulseBot
    Disallow: /internal/
    Disallow: /paywalled/
    Allow: /news/
    Crawl-delay: 2
    """
    checker = RobotsChecker()
    checker.set_cached_robots("example.com", robots_txt)

    # Allowed paths
    assert checker.is_allowed("https://example.com/news/article-1", "EarthPulseBot")
    assert checker.is_allowed("https://example.com/public-info", "EarthPulseBot")

    # Disallowed paths for EarthPulseBot
    assert not checker.is_allowed("https://example.com/internal/data", "EarthPulseBot")
    assert not checker.is_allowed("https://example.com/paywalled/premium-story", "EarthPulseBot")

    # Crawl delay
    assert checker.get_crawl_delay("example.com", "EarthPulseBot") == 2.0


def test_source_policy_engine_allowed():
    engine = SourcePolicyEngine()
    result = engine.evaluate_publisher("thehindu.com", terms_url="https://www.thehindu.com/terms")
    assert result["status"] == PolicyEligibility.ALLOWED


def test_source_policy_engine_anti_bot_domain():
    engine = SourcePolicyEngine()
    # High-friction anti-bot / restricted test domain
    result = engine.evaluate_publisher("reuters.com")
    assert result["status"] in (PolicyEligibility.RESTRICTED, PolicyEligibility.UNCERTAIN)
