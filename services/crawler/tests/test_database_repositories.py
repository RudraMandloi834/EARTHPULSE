from unittest.mock import MagicMock, patch
from uuid import uuid4
from crawler.database.article_repository import ArticleRepository
from crawler.database.checkpoint_repository import CheckpointRepository
from crawler.database.publisher_repository import PublisherRepository
from crawler.items.article_item import ExtractedArticle


@patch("crawler.database.publisher_repository.get_db_connection")
def test_publisher_repository_get_by_domain(mock_conn):
    mock_cur = MagicMock()
    mock_cur.description = [("id",), ("name",), ("canonical_domain",)]
    mock_cur.fetchone.return_value = (uuid4(), "The Hindu", "thehindu.com")
    mock_conn.return_value.__enter__.return_value.cursor.return_value.__enter__.return_value = mock_cur

    repo = PublisherRepository()
    pub = repo.get_publisher_by_domain("thehindu.com")
    assert pub is not None
    assert pub["name"] == "The Hindu"
    assert pub["canonical_domain"] == "thehindu.com"


@patch("crawler.database.checkpoint_repository.get_db_connection")
def test_checkpoint_repository_lifecycle(mock_conn):
    mock_cur = MagicMock()
    run_uuid = uuid4()
    mock_cur.fetchone.return_value = (run_uuid,)
    mock_conn.return_value.__enter__.return_value.cursor.return_value.__enter__.return_value = mock_cur

    repo = CheckpointRepository()
    run_id = repo.start_run(worker_id="test-worker", execution_mode="TEST")
    assert run_id == run_uuid

    repo.finish_run(
        run_id=run_id,
        status="COMPLETED",
        sources_attempted=1,
        sources_succeeded=1,
        sources_failed=0,
        articles_discovered=10,
        articles_accepted=8,
        articles_duplicate=2
    )
    assert mock_cur.execute.call_count == 2


@patch("crawler.database.article_repository.get_db_connection")
def test_article_repository_queries(mock_conn):
    mock_cur = MagicMock()
    mock_cur.fetchone.return_value = (1,)
    mock_conn.return_value.__enter__.return_value.cursor.return_value.__enter__.return_value = mock_cur

    repo = ArticleRepository()
    src_id = uuid4()
    assert repo.exists_by_source_and_url_hash(src_id, "hash123") is True
    assert repo.exists_by_content_fingerprint(uuid4(), "fp123") is True
