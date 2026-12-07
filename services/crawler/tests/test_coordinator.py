from unittest.mock import MagicMock, patch
from uuid import uuid4
from crawler.scheduling.crawl_coordinator import CrawlCoordinator


@patch("crawler.scheduling.crawl_coordinator.PublisherRepository")
@patch("crawler.scheduling.crawl_coordinator.CheckpointRepository")
@patch("crawler.scheduling.crawl_coordinator.SourcePolicyEngine")
def test_coordinator_unknown_publisher(mock_engine, mock_chk, mock_pub):
    coordinator = CrawlCoordinator()
    result = coordinator.run_publisher_crawl("non-existent-domain.com")
    assert result["success"] is False
    assert "No crawl configuration found" in result["error"]


@patch("crawler.scheduling.crawl_coordinator.PublisherRepository")
@patch("crawler.scheduling.crawl_coordinator.CheckpointRepository")
@patch("crawler.scheduling.crawl_coordinator.SourcePolicyEngine")
def test_coordinator_policy_rejection(mock_engine, mock_chk, mock_pub):
    mock_pub_inst = mock_pub.return_value
    mock_pub_inst.get_publisher_by_domain.return_value = {
        "id": uuid4(),
        "canonical_domain": "thehindu.com",
        "terms_url": "https://thehindu.com/terms"
    }

    mock_engine_inst = mock_engine.return_value
    mock_engine_inst.evaluate_publisher.return_value = {
        "status": "RESTRICTED",
        "rationale": "Commercial terms prohibited"
    }

    coordinator = CrawlCoordinator()
    result = coordinator.run_publisher_crawl("thehindu.com")
    assert result["success"] is False
    assert "Policy rejection" in result["error"]
