from unittest.mock import MagicMock, patch
from config.settings import CrawlerSettings, normalize_postgres_url
from crawler.scheduling.crawl_coordinator import CrawlCoordinator


def test_normalize_postgres_url_variants():
    assert (
        normalize_postgres_url("postgres://user:pass@db.example.com:5432/earthpulse")
        == "postgresql://user:pass@db.example.com:5432/earthpulse"
    )
    assert (
        normalize_postgres_url("postgres://user:pass@ep-cloud.neon.tech:5432/neondb?sslmode=require")
        == "postgresql://user:pass@ep-cloud.neon.tech:5432/neondb?sslmode=require"
    )
    assert (
        normalize_postgres_url(
            "jdbc:postgresql://127.0.0.1:5433/earthpulse",
            username="earthpulse_admin",
            password="secret",
        )
        == "postgresql://earthpulse_admin:secret@127.0.0.1:5433/earthpulse"
    )


def test_crawler_settings_falls_back_to_shared_database_url(monkeypatch):
    monkeypatch.delenv("EARTHPULSE_CRAWLER_DATABASE_URL", raising=False)
    monkeypatch.setenv("DATABASE_URL", "postgres://neon_user:neon_pw@ep-host.neon.tech/neondb")
    cfg = CrawlerSettings()
    assert cfg.database_url == "postgresql://neon_user:neon_pw@ep-host.neon.tech/neondb"


@patch("crawler.scheduling.crawl_coordinator.PublisherRepository")
@patch("crawler.scheduling.crawl_coordinator.CheckpointRepository")
@patch("crawler.scheduling.crawl_coordinator.SourcePolicyEngine")
def test_coordinator_falls_back_to_listing_spider_when_sitemap_empty(mock_engine, mock_chk, mock_pub):
    mock_pub_inst = mock_pub.return_value
    mock_pub_inst.get_publisher_by_domain.return_value = None
    mock_engine.return_value.evaluate_publisher.return_value = {"status": "ALLOWED", "rationale": "OK"}
    mock_chk.return_value.start_run.return_value = None

    coordinator = CrawlCoordinator()
    coordinator._execute_spider_process = MagicMock(
        side_effect=[
            ({"success": True, "stats": {"crawler/articles_discovered": 0}}, False),
            ({"success": True, "stats": {"crawler/articles_discovered": 4, "crawler/articles_persisted": 4}}, False),
        ]
    )

    res = coordinator.run_publisher_crawl("thehindu.com", max_duration_seconds=90)
    assert res["success"] is True
    assert res["articles_discovered"] == 4
    assert res["articles_persisted"] == 4
    assert coordinator._execute_spider_process.call_count == 2


@patch("crawler.scheduling.crawl_coordinator.PublisherRepository")
@patch("crawler.scheduling.crawl_coordinator.CheckpointRepository")
@patch("crawler.scheduling.crawl_coordinator.SourcePolicyEngine")
def test_coordinator_skips_disabled_test_fixtures_in_batch_mode(mock_engine, mock_chk, mock_pub):
    coordinator = CrawlCoordinator()
    coordinator.run_publisher_crawl = MagicMock(
        return_value={"success": True, "articles_persisted": 2}
    )

    results = coordinator.run_all_eligible(
        max_articles_per_publisher=5,
        max_duration_seconds=120,
    )
    # testnewswire.example.com must never be crawled in batch mode
    called_targets = [call.kwargs["domain_or_name"] for call in coordinator.run_publisher_crawl.call_args_list]
    assert "testnewswire.example.com" not in called_targets
    # The CLI timeout must be propagated into every bounded publisher crawl.
    assert coordinator.run_publisher_crawl.call_args_list
    for call in coordinator.run_publisher_crawl.call_args_list:
        assert 0 < call.kwargs["max_duration_seconds"] <= 120
    assert all(r["success"] for r in results)


@patch("crawler.scheduling.crawl_coordinator.PublisherRepository")
@patch("crawler.scheduling.crawl_coordinator.CheckpointRepository")
@patch("crawler.scheduling.crawl_coordinator.SourcePolicyEngine")
def test_batch_mode_skips_publishers_when_budget_is_exhausted(mock_engine, mock_chk, mock_pub):
    coordinator = CrawlCoordinator()
    coordinator.run_publisher_crawl = MagicMock(
        return_value={"success": True, "articles_persisted": 1}
    )

    results = coordinator.run_all_eligible(max_articles_per_publisher=5, max_duration_seconds=0)

    # A zero-second budget must not start any crawl.
    assert coordinator.run_publisher_crawl.call_count == 0
    assert results
    assert all(r["success"] is False for r in results)
    assert all("budget exhausted" in r["error"] for r in results)


def test_crawler_reuses_connection_and_enforces_ssl_on_remote_aiven_url():
    from crawler.database.connection import DatabaseConnectionPool, build_connect_kwargs

    aiven_url = "postgresql://avnadmin:secret@pg-4946392-demo.a.aivencloud.com:24680/defaultdb"
    remote_kwargs = build_connect_kwargs(aiven_url)
    assert remote_kwargs["sslmode"] == "require"
    assert remote_kwargs["connect_timeout"] == 10

    local_kwargs = build_connect_kwargs("postgresql://earthpulse_admin:pass@127.0.0.1:5433/earthpulse")
    assert "sslmode" not in local_kwargs

    mock_conn = MagicMock()
    mock_conn.closed = False
    mock_conn.info.transaction_status = 0  # IDLE

    with patch("crawler.database.connection.psycopg.connect", return_value=mock_conn) as mock_connect:
        pool = DatabaseConnectionPool(aiven_url)
        with pool.get_connection() as c1:
            assert c1 is mock_conn
        with pool.get_connection() as c2:
            assert c2 is mock_conn
        assert mock_connect.call_count == 1
        pool.close()
        mock_conn.close.assert_called_once()
