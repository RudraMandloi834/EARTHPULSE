# EARTHPULSE — Production Readiness Checklist

This checklist is derived from the repository, not from an assumed provider dashboard. Items
marked **manual** require a setting in Vercel, Render, Neon, GitHub, or an external scheduler;
they cannot be verified from the codebase alone.

## 1. News pipeline

| Check | Where | Status |
| :--- | :--- | :--- |
| Curated publisher catalogue is reconciled on every backend start (no duplicate domains) | `PublisherRegistryService.initSeedCatalogue()` | Code |
| New curated feeds run through the existing policy engine before polling | `PublisherRegistryService.verifySeededPublisherPolicy()` | Code |
| Only `ALLOWED`, active, non-HTML sources are polled | `PublisherSourceRepository.findDueSourceIdsForUpdate` | Code |
| RSS/API collection writes `collection_runs.execution_mode = 'SCHEDULED'` | `CollectionCoordinator` | Code |
| Optional Scrapy runs cannot overwrite the RSS status | `firstPartyNewsService` + workflow summary filter `execution_mode = 'SCHEDULED'` | Code |
| Last-run accepted-article count is exposed separately from source success | `lastRunArticlesAccepted` in `/api/v1/news/feed/status` | Code |
| Processing drains pending collected articles after collection | Stage 3 of `news-collector.yml` | Code |
| Crawler `--timeout` bounds the whole batch, not just one publisher | `runner.py` + `CrawlCoordinator.run_all_eligible` | Code |
| Crawler page/article budget fits the CI stage | `services/crawler/config/publishers.yaml` | Code |
| Transient `POLICY_RESTRICTED` sources can be recovered safely | `V11__recover_transient_policy_restrictions.sql` + `reset_source_locks` input | Code |
| GitHub `schedule` cron is treated as best-effort | `docs/DEPLOYMENT.md` §6.4 | Manual |
| External scheduler dispatches the existing workflow | `POST /api/v1/ops/collector/trigger` | Manual env + scheduler |

## 2. Required environment variables

### Vercel (`apps/web`)

- `NEON_DATABASE_URL` (server-only, pooled Neon URL with `sslmode=require`)
- `BACKEND_API_URL` (server-only Render API base; defaults to `https://earthpulse-a46u.onrender.com/api/v1`)
- `COLLECTOR_TRIGGER_SECRET` (server-only shared secret)
- `GITHUB_DISPATCH_TOKEN` (server-only fine-grained PAT with Actions: write)
- `GITHUB_REPOSITORY` / `GITHUB_DISPATCH_REF` (optional; defaults are correct for this repo)
- Optional: `OPENAQ_API_KEY`, `NEBULA_API_KEY`, `RETAIL_GOLD_FEED_URL`,
  `RETAIL_GOLD_API_KEY`, `NEXT_PUBLIC_CESIUM_ION_TOKEN`

### Render (`services/api`)

- `SPRING_PROFILES_ACTIVE=prod`
- `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`
- `CORS_ALLOWED_ORIGINS=https://earthpulse11.vercel.app`
- `EARTHPULSE_ADMIN_API_KEY` (required by the prod profile)
- `EARTHPULSE_COLLECTION_MODE=NONE`, `EARTHPULSE_PROCESSING_MODE=NONE`
- `SEED_DEMO_DATA=false`
- `PUBLISHER_SEED_CATALOGUE_ENABLED=true` (default)

### GitHub Actions secrets

- `SPRING_DATASOURCE_URL` or `DATABASE_URL`
- `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`
- `EARTHPULSE_ADMIN_API_KEY`

Never prefix database URLs, GitHub tokens, or provider keys with `NEXT_PUBLIC_`.

## 3. Dashboard features

| Feature | Backing route | Provider key |
| :--- | :--- | :--- |
| News feed, countries, location feed | `/api/v1/news/*` (Vercel → Neon) | none |
| News status/freshness | `/api/v1/news/feed/status` (Vercel → Neon) | none |
| Weather, air quality, geocoding, radar | `/api/v1/weather/*` (Vercel) | none (OpenAQ optional) |
| Gold / silver / fuel | `/api/v1/market/pulse` (Vercel) | `NEBULA_API_KEY` optional; fuel is keyless |
| Spatial events / archive | Render `/api/v1/events*` | none |
| Health | Render `/api/v1/health`, `/api/v1/health/ready`, `/actuator/health` | none |

## 4. Verification commands

```bash
# Frontend
cd apps/web && npx vitest run && npm run build

# Backend
cd services/api && ./mvnw -B test

# Crawler
cd services/crawler && .venv/bin/python -m pytest -q

# Workflow YAML
python -c "import yaml; yaml.safe_load(open('.github/workflows/news-collector.yml'))"
```

Production smoke checks:

```bash
curl -s https://earthpulse11.vercel.app/api/v1/news/feed/status | jq '{dataFreshness,activePublishersCount,allowedActiveRssSourcesCount,lastCollectionStatus,lastCollectionError,lastRunArticlesAccepted}'
curl -s "https://earthpulse11.vercel.app/api/v1/news/feed?timeRange=24h&size=5" | jq '.items[] | {title,countryCode,latitude,longitude}'
curl -s https://earthpulse-a46u.onrender.com/api/v1/health/ready
```

Healthy signs:

- `allowedActiveRssSourcesCount` grows beyond the original 5 after the first deploy/run.
- `lastCollectionStatus` is `COMPLETED` (or `COMPLETED_WITH_ERRORS`), and
  `lastCollectionError` is not a Scrapy timeout.
- Feed items include non-`IN` countries with country-level coordinates.
- `lastRunArticlesAccepted` reflects the RSS run, not the optional crawler.

## 5. Known external limitations

- **GitHub cron** is not guaranteed to fire exactly every 10 minutes. Use the external trigger
  in `docs/DEPLOYMENT.md` §6.4 for a dependable cadence.
- **Render free tier** can sleep; the first request after sleep is slow. News reads on Vercel go
  directly to Neon and do not depend on Render.
- **Publishers** control their own publication cadence; a 10-minute collection cycle cannot
  create new stories that publishers have not published.
- **Country centroids** are used only when a city/region cannot be verified. This is
  intentional country-level precision, not fabricated city data.
