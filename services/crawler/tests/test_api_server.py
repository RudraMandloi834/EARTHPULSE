from unittest.mock import MagicMock, patch
import pytest
from aiohttp.test_utils import TestClient, TestServer
from crawler.api.server import create_app


@pytest.fixture
async def client():
    app = create_app()
    server = TestServer(app)
    client = TestClient(server)
    await client.start_server()
    yield client
    await client.close()


@pytest.mark.asyncio
async def test_api_health(client):
    with patch("crawler.api.server.get_db_connection") as mock_conn:
        mock_cursor = MagicMock()
        mock_cursor.__enter__.return_value.fetchone.return_value = (1,)
        mock_conn.return_value.__enter__.return_value.cursor.return_value = mock_cursor

        resp = await client.get("/health")
        assert resp.status == 200
        data = await resp.json()
        assert data["status"] == "UP"
        assert data["service"] == "earthpulse-crawler"


@pytest.mark.asyncio
async def test_api_status(client):
    resp = await client.get("/status")
    assert resp.status == 200
    data = await resp.json()
    assert "status" in data
    assert "configured_publishers" in data
    assert "user_agent" in data


@pytest.mark.asyncio
async def test_api_pause_resume(client):
    pause_resp = await client.post("/pause")
    assert pause_resp.status == 200
    p_data = await pause_resp.json()
    assert p_data["status"] == "PAUSED"

    status_resp = await client.get("/status")
    assert (await status_resp.json())["status"] == "PAUSED"

    resume_resp = await client.post("/resume")
    assert resume_resp.status == 200
    r_data = await resume_resp.json()
    assert r_data["status"] == "RESUMED"


@pytest.mark.asyncio
async def test_api_trigger_crawl(client):
    with patch("crawler.api.server._execute_crawl_background") as mock_bg:
        resp = await client.post("/crawl", json={"publisher": "thehindu.com", "max_articles": 5})
        assert resp.status == 202
        data = await resp.json()
        assert data["status"] == "ACCEPTED"
        assert data["publisher"] == "thehindu.com"
