import asyncio
import datetime
import json
import logging
from typing import Any, Dict
from uuid import UUID
from aiohttp import web

from config.settings import settings
from crawler.database.checkpoint_repository import CheckpointRepository
from crawler.database.connection import get_db_connection
from crawler.database.publisher_repository import PublisherRepository
from crawler.policies.publisher_config import load_publisher_configs
from crawler.scheduling.crawl_coordinator import CrawlCoordinator

logger = logging.getLogger("crawler.api")

# Operational State
crawler_state: Dict[str, Any] = {
    "is_paused": False,
    "active_crawls": 0,
    "last_crawl_time": None,
}


def json_serializer(obj: Any) -> Any:
    """JSON serializer for objects not serializable by default json code."""
    if isinstance(obj, (datetime.datetime, datetime.date)):
        return obj.isoformat()
    if isinstance(obj, UUID):
        return str(obj)
    raise TypeError(f"Type {type(obj)} not serializable")


def json_response(data: Any, status: int = 200) -> web.Response:
    return web.Response(
        text=json.dumps(data, default=json_serializer),
        status=status,
        content_type="application/json"
    )


async def handle_health(request: web.Request) -> web.Response:
    """Health check endpoint verifying database connectivity."""
    db_ok = False
    try:
        with get_db_connection() as conn:
            with conn.cursor() as cur:
                cur.execute("SELECT 1;")
                db_ok = cur.fetchone()[0] == 1
    except Exception as e:
        logger.error(f"Database health check failed: {e}")

    status_code = 200 if db_ok else 503
    return json_response({
        "status": "UP" if db_ok else "DEGRADED",
        "service": "earthpulse-crawler",
        "version": settings.crawler_version,
        "database_connected": db_ok,
        "timestamp": datetime.datetime.now(datetime.timezone.utc).isoformat(),
    }, status=status_code)


async def handle_status(request: web.Request) -> web.Response:
    """Returns current runtime status and active publisher count."""
    configs = load_publisher_configs()
    return json_response({
        "status": "PAUSED" if crawler_state["is_paused"] else "RUNNING",
        "is_paused": crawler_state["is_paused"],
        "active_crawls": crawler_state["active_crawls"],
        "last_crawl_time": crawler_state["last_crawl_time"],
        "configured_publishers": len(configs),
        "enabled_publishers": len([c for c in configs if c.enabled]),
        "user_agent": settings.crawler_user_agent,
    })


async def handle_get_runs(request: web.Request) -> web.Response:
    """Retrieves recent collection runs."""
    limit = int(request.query.get("limit", 20))
    repo = CheckpointRepository()
    runs = repo.get_recent_runs(limit=limit)
    return json_response({"runs": runs, "count": len(runs)})


async def _execute_crawl_background(domain: str, max_articles: int):
    crawler_state["active_crawls"] += 1
    coordinator = CrawlCoordinator()
    try:
        # Run blocking crawl in asyncio worker thread
        await asyncio.to_thread(
            coordinator.run_publisher_crawl,
            domain_or_name=domain,
            execution_mode="API_TRIGGERED",
            max_articles=max_articles
        )
    except Exception as e:
        logger.error(f"Background crawl execution error for {domain}: {e}")
    finally:
        crawler_state["active_crawls"] = max(0, crawler_state["active_crawls"] - 1)
        crawler_state["last_crawl_time"] = datetime.datetime.now(datetime.timezone.utc).isoformat()


async def handle_trigger_crawl(request: web.Request) -> web.Response:
    """Triggers an asynchronous crawl run for a target publisher."""
    # Authenticate if api_key is configured
    if settings.api_key:
        req_key = request.headers.get("X-Crawler-Key")
        if req_key != settings.api_key:
            return json_response({"error": "Unauthorized: invalid X-Crawler-Key"}, status=401)

    if crawler_state["is_paused"]:
        return json_response({"error": "Crawler service is currently paused"}, status=423)

    try:
        body = await request.json()
    except Exception:
        body = {}

    publisher = body.get("publisher", "thehindu.com")
    max_articles = body.get("max_articles", 10)

    # Launch background task
    asyncio.create_task(_execute_crawl_background(publisher, max_articles))

    return json_response({
        "status": "ACCEPTED",
        "message": f"Crawl triggered for '{publisher}'",
        "publisher": publisher,
        "max_articles": max_articles,
    }, status=202)


async def handle_pause(request: web.Request) -> web.Response:
    crawler_state["is_paused"] = True
    return json_response({"status": "PAUSED", "is_paused": True})


async def handle_resume(request: web.Request) -> web.Response:
    crawler_state["is_paused"] = False
    return json_response({"status": "RESUMED", "is_paused": False})


def create_app() -> web.Application:
    app = web.Application()
    app.router.add_get("/health", handle_health)
    app.router.add_get("/status", handle_status)
    app.router.add_get("/runs", handle_get_runs)
    app.router.add_post("/crawl", handle_trigger_crawl)
    app.router.add_post("/pause", handle_pause)
    app.router.add_post("/resume", handle_resume)
    return app


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    app = create_app()
    web.run_app(app, host=settings.api_host, port=settings.api_port)
