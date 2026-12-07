# EARTHPULSE News Web Crawler Microservice (`services/crawler`)

Production-oriented, policy-compliant Scrapy web crawling microservice designed to expand EARTHPULSE's worldwide news coverage beyond RSS feeds and official APIs.

## 1. Architectural Role

- **Phase 13K Integration**: Operates alongside the Java Spring Boot collection engine (Phase 13H) and processing pipeline (Phase 13I).
- **Direct Database Ingestion**: Inserts directly into `collected_articles` with `collection_method = 'WEB_CRAWLER'` and `processing_status = 'PENDING'`, triggering Phase 13I without duplicate pipelines.
- **Strict Deduplication Parity**: Calculates identical normalized canonical URLs, SHA-256 URL hashes, and content fingerprints (`sha256(title|domain)`) as Java's `ArticleIdentityEngine`.
- **Zero Copyright Infringement**: Stores headlines, canonical URLs, publication timestamps, authors, and short excerpts (strictly bounded to max 1,000 characters). Never scrapes or stores full copyrighted article bodies.

## 2. Policy & Compliance Guarantees

- **Non-Disguised Identity**: Identifies transparently via User-Agent:
  ```
  EarthPulseBot/1.0 (+https://earthpulse.net/bot; news-indexer@earthpulse.net)
  ```
- **Robots.txt & Crawl Delay**: Strictly obeys `robots.txt` disallow rules and per-publisher `Crawl-delay` directives.
- **No IP Rotation or Evasion**: Halts immediately on HTTP 403 Forbidden. Never utilizes proxy rotation or CAPTCHA solving.
- **SSRF & Network Shield**: Blocks loopback (`127.0.0.0/8`, `::1`), RFC 1918 private ranges (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), and cloud metadata services (`169.254.169.254`).

## 3. Five-Tier Metadata Extraction Hierarchy

1. **Tier 1 — JSON-LD**: Schema.org `NewsArticle`, `Article`, `@graph` structures.
2. **Tier 2 — Open Graph & Twitter Cards**: `og:title`, `og:description`, `article:published_time`.
3. **Tier 3 — Publisher Selectors**: Curated CSS/XPath rules from `config/publishers.yaml`.
4. **Tier 4 — Standard HTML Metadata**: `<link rel="canonical">`, `<meta name="description">`, `<title>`.
5. **Tier 5 — Semantic Fallbacks**: Primary `<h1>` headline and initial `<p>` excerpt.

## 4. Local Quickstart

### Virtual Environment Setup

```bash
cd services/crawler
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
```

### Running Tests

```bash
pytest tests
```

### Running a Crawl via CLI

```bash
# Single publisher crawl (e.g., The Hindu)
python -m crawler.scheduling.runner --mode=SINGLE --publisher=thehindu.com --max-articles=10

# Batch crawl across all enabled publishers
python -m crawler.scheduling.runner --mode=ALL --max-articles=20
```

### Starting the Operations REST API

```bash
python crawler/api/server.py
```

Endpoints:
- `GET /health`: Service health and PostgreSQL connection check.
- `GET /status`: Runtime operational status, active crawls, and configured publishers.
- `GET /runs`: Historical collection execution logs.
- `POST /crawl`: Trigger asynchronous background crawl (`{"publisher": "thehindu.com", "max_articles": 10}`).
- `POST /pause`: Halt automated crawling.
- `POST /resume`: Resume automated crawling.
