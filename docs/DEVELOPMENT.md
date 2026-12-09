# EARTHPULSE — Development Guide

> Practical setup and workflow for contributors. For architecture see [`ARCHITECTURE.md`](ARCHITECTURE.md); for deployment see [`DEPLOYMENT.md`](DEPLOYMENT.md).

---

## 1. Prerequisites

| Tool | Minimum | Purpose |
| :--- | :--- | :--- |
| Node.js | 20 LTS | Next.js app |
| npm | 10 | Frontend dependencies |
| Java JDK | 21 | Spring Boot API |
| Maven | 3.9 (or `./mvnw`) | Backend build/test |
| Python | 3.12+ | Scrapy crawler |
| Docker + Compose | current | PostgreSQL 16 + PostGIS 3.4 |
| `psql` (optional) | current | Manual DB inspection |
| `git` | current | Version control |

Check locally:

```bash
node -v && npm -v
java -version
./services/api/mvnw -v
python3 --version
docker --version && docker compose version
```

---

## 2. Repository layout

```text
apps/web                 Next.js app + /api/v1 route handlers
services/api             Spring Boot modular monolith + Flyway migrations
services/crawler         Scrapy crawler + operations API
infrastructure/docker    PostGIS bootstrap
docs                     Architecture, design, API, sources, history
scripts                  dev-setup.sh, health-check.sh
.github/workflows        CI + scheduled news collection
```

---

## 3. Environment files

Copy the templates:

```bash
cp .env.example .env
cp apps/web/.env.example apps/web/.env.local
```

Rules:

- `.env` and `.env.local` are git-ignored. Never commit real values.
- Use `#` for comments in `.env`. Docker Compose does **not** accept shell-style `//` lines and will fail with `unexpected character "/" in variable name`.
- `NEXT_PUBLIC_*` values are embedded in the browser bundle. Only truly public values belong there.
- Server-only keys (`NEON_DATABASE_URL`, `NEBULA_API_KEY`, `OPENAQ_API_KEY`, `THENEWSAPI_API_KEY`, `SPRING_DATASOURCE_PASSWORD`) must stay unprefixed and server-side.

Minimal local values:

```dotenv
# root .env
POSTGRES_DB=earthpulse
POSTGRES_USER=earthpulse_admin
POSTGRES_PASSWORD=change-me-locally
POSTGRES_PORT=5433
SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5433/earthpulse
SPRING_DATASOURCE_USERNAME=earthpulse_admin
SPRING_DATASOURCE_PASSWORD=change-me-locally
SPRING_PROFILES_ACTIVE=dev
EARTHPULSE_COLLECTION_MODE=CONTINUOUS
EARTHPULSE_PROCESSING_MODE=CONTINUOUS
CORS_ALLOWED_ORIGINS=http://localhost:3000
BACKEND_API_URL=http://127.0.0.1:8080/api/v1

# apps/web/.env.local
BACKEND_API_URL=http://127.0.0.1:8080/api/v1
NEON_DATABASE_URL=postgresql://earthpulse_admin:change-me-locally@127.0.0.1:5433/earthpulse
```

> The frontend calls `/api/v1/*` on its own origin; the catch-all Next.js route proxies
> backend-owned paths to `BACKEND_API_URL`. `NEXT_PUBLIC_API_BASE_URL` is deprecated.

> The Next.js route handlers read `NEON_DATABASE_URL` (or `DATABASE_URL`). For local Docker, point it at the PostGIS container.

---

## 4. Start the database

```bash
docker compose up -d postgres
docker compose ps
```

Default: `127.0.0.1:5433`, database `earthpulse`, user `earthpulse_admin`, PostGIS initialized from `infrastructure/docker/init.sql`.

Inspect:

```bash
psql "postgresql://earthpulse_admin:change-me-locally@127.0.0.1:5433/earthpulse" -c '\dt'
```

Reset local data (destructive — only when you intend it):

```bash
docker compose down -v
docker compose up -d postgres
```

---

## 5. Run the backend

```bash
cd services/api
./mvnw spring-boot:run
```

Flyway applies migrations at startup; Hibernate validates the schema. Health:

```bash
curl -s http://localhost:8080/api/v1/health
curl -s http://localhost:8080/actuator/health
```

Useful local modes (root `.env`):

- `EARTHPULSE_COLLECTION_MODE=CONTINUOUS` — continuously collect due RSS/API sources.
- `EARTHPULSE_PROCESSING_MODE=CONTINUOUS` — continuously drain pending articles.
- `INGESTION_SCHEDULER_ENABLED=true` — poll USGS/GDACS/NASA/NOAA.
- Set processing/collection to `NONE` when you only want to serve reads.

Manual triggers:

```bash
curl -X POST "http://localhost:8080/api/v1/collection/trigger?batchSize=10&maxDurationSeconds=60"
curl -X POST "http://localhost:8080/api/v1/processing/trigger?batchSize=50"
```

---

## 6. Run the frontend

```bash
cd apps/web
npm install
npm run dev
```

Open <http://localhost:3000>.

Notes:

- `predev`/`prebuild` run `copy-cesium`, copying Cesium workers/assets into `public/cesium/`. If the globe is blank, confirm that directory exists.
- The app calls same-origin `/api/v1/*` routes for news/weather/market. Those routes need `NEON_DATABASE_URL` for news.
- Events/archive/intelligence call same-origin `/api/v1/*`; the catch-all route proxies them to `BACKEND_API_URL`, so the Spring API must be running for those panels.
- If port 3000 is busy, use `npm run dev -- -p 3001` and update `CORS_ALLOWED_ORIGINS` if you hit the Spring API.

---

## 7. Run the crawler

```bash
cd services/crawler
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt

pytest -q tests
python -m crawler.scheduling.runner --mode=SINGLE --publisher=thehindu.com --max-articles=5
python crawler/api/server.py   # ops API on 127.0.0.1:8090
```

Environment:

- `EARTHPULSE_CRAWLER_DATABASE_URL` (or shared `DATABASE_URL` / `SPRING_DATASOURCE_URL`).
- `EARTHPULSE_CRAWLER_WORKER_ID`.
- `EARTHPULSE_CRAWLER_MAX_CRAWL_DURATION_SECONDS`.
- `EARTHPULSE_CRAWLER_API_KEY` if the ops API is reachable beyond localhost.

Only publishers configured in `config/publishers.yaml` with `enabled: true` are crawled.

---

## 8. Tests, lint, and builds

```bash
# Frontend
cd apps/web
npm run lint
npm test
npm run build

# Backend
cd services/api
./mvnw test
./mvnw package -DskipTests

# Crawler
cd services/crawler
pytest -q tests

# Compose validation (avoid the local .env if it contains // comments)
cd ../..
docker compose --env-file .env.example config
```

Backend integration tests use Testcontainers and require Docker. If Docker is unavailable, unit tests still run but integration tests may fail to start.

---

## 9. Coding conventions

### General

- Keep the existing directory boundaries (`apps/web`, `services/api`, `infrastructure/docker`).
- Prefer small, reviewable changes. Do not perform uncontrolled refactors.
- Inspect before modifying; do not assume the architecture in old reports is current.

### Frontend

- TypeScript strict mode; avoid `any` unless unavoidable and documented.
- Keep server-only logic under `src/lib/server/**`; never import it into client components.
- Use the Midnight Orbit tokens from `docs/design-system.md`; do not introduce ad-hoc colors.
- Preserve the globe-first visual language and carousel timing unless a task explicitly changes it.
- Add tests for meaningful logic (filters, ranking, caches, reconciliation).

### Backend

- Keep `/api/v1/*` prefixes and explicit DTO records.
- Use structured errors (`ErrorResponse`) and standard HTTP status codes.
- Add Flyway migrations as new forward-only files; never edit an applied migration.
- Add JUnit tests for controllers/services and integration tests where spatial SQL matters.
- Do not add Redis/Kafka/Kubernetes unless a phase explicitly requires and justifies them.

### Crawler

- Obey robots and crawl delays. Never add proxy rotation or CAPTCHA solving.
- Keep SSRF/private-range blocking enabled.
- Store only headlines, URLs, timestamps, authors, and bounded excerpts — not full article bodies.
- Add pytest coverage for extractors, policies, and pipelines.

### Data integrity

- **Never fabricate real-time data.** Production pipelines must not generate synthetic events, articles, coordinates, or prices.
- Tests may use fixtures/mocks, clearly marked as such.
- Preserve real timestamps and provenance; mark fallback/estimated confidence explicitly.

---

## 10. Troubleshooting

| Symptom | Likely cause | Fix |
| :--- | :--- | :--- |
| `docker compose` fails: `unexpected character "/" in variable name` | `.env` contains `//` comment lines | Replace with `#`. |
| News feed returns `EMPTY`/`NO_MATCHES` | Database has no processed articles in the window | Run collection/processing; check `/api/v1/news/feed/status`. |
| Feed route errors with DB configuration | `NEON_DATABASE_URL` missing/invalid | Set it in `apps/web/.env.local`; confirm the DB is reachable. |
| Globe canvas blank | Cesium assets not copied or WebGL unavailable | Run `npm run copy-cesium`; check the WebGL fallback; try a WebGL-capable browser. |
| Platform panels empty | Spring API not running or `BACKEND_API_URL` wrong | Start `services/api`; verify the proxy URL and server logs. |
| Weather/market shows `UNAVAILABLE` | Provider down, key missing, or rate-limited | Check the response `status`/attribution; configure optional keys; wait for backoff. |
| Backend tests fail at container start | Docker/Testcontainers unavailable | Start Docker; retry; or run unit tests only. |
| Port already in use | Another dev server | Use a different port and update CORS/base URLs. |

---

## 11. Performance notes for contributors

The homepage and platform were profiled with a production build and a simulated slow news API. When changing the globe or homepage:

- Do not block first paint on the feed or Cesium.
- Keep the Cesium chunk preload in `cesiumGlobeLoader.ts`; do not create duplicate Viewers.
- Do not reintroduce a serial feed-window waterfall on the critical path without measuring.
- Keep closed drawers lazy.
- Preserve the last-good snapshot re-filter (never show out-of-window stories).
- Measure before/after if you touch navigation or initial render, and report real numbers.

---

## 12. Documentation expectations

When you change architecture, providers, endpoints, or environment variables, update the matching doc:

- `docs/ARCHITECTURE.md` — component/boundary changes.
- `docs/SYSTEM_DESIGN.md` — behaviour, caches, retries, jobs.
- `docs/DATA_SOURCES.md` — new/removed providers.
- `docs/API_REFERENCE.md` — endpoints/params/responses.
- `docs/DEPLOYMENT.md` — hosting/secrets/migrations.
- `docs/SECURITY.md` — security posture.
- `README.md` — user-facing overview.

Historical phase reports under `docs/phase_*` should not be rewritten as if they described the current code; add new docs instead.
