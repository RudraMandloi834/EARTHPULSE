# EARTHPULSE Operations — PostgreSQL Backup, Recovery & Scheduled Collector Runbook

## 1. PostgreSQL + PostGIS Backups (`compose.yaml` / Cloud Postgres)

All EARTHPULSE persistent intelligence (`events`, `news_publishers`, `publisher_sources`, `collected_articles`, `processed_articles`, `event_corroboration_snapshots`, `collection_runs`, `processing_runs`) resides in a single PostgreSQL 16 + PostGIS 3.4 database (`earthpulse`).

### Local Docker Backup (`pg_dump`)
```bash
mkdir -p backups
docker exec earthpulse-postgres pg_dump -U "${POSTGRES_USER:-earthpulse_admin}" -d "${POSTGRES_DB:-earthpulse}" \
  --format=custom --compress=9 > "backups/earthpulse_$(date -u +%Y%m%dT%H%M%SZ).dump"
```

### Restore & Verification
```bash
# Restore into a fresh database (PostGIS extension enabled via infrastructure/docker/init.sql)
cat backups/earthpulse_YYYYMMDDTHHMMSSZ.dump | docker exec -i earthpulse-postgres pg_restore \
  -U "${POSTGRES_USER:-earthpulse_admin}" -d "${POSTGRES_DB:-earthpulse}" --clean --if-exists --no-owner
```

For managed cloud PostgreSQL (e.g. Neon, Supabase, or Render Postgres), configure provider point-in-time recovery (PITR) / daily snapshots in addition to periodic `pg_dump --format=custom` exports before major schema migrations.

---

## 2. Scheduled GitHub Actions Collector Activation & Recovery (`.github/workflows/news-collector.yml`)

- **Required Repository Secrets (names only):**
  - Primary connection URI: configure **either** `SPRING_DATASOURCE_URL` **or** `DATABASE_URL` (`postgres://...`, `postgresql://...`, or `jdbc:postgresql://...`; SSL query params such as `?sslmode=require` are preserved automatically).
  - Separate credentials (required only if username/password are not embedded in the URI): `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`.
- **Three-Stage Independent Execution Flow (`7,37 * * * *`):**
  1. `db-config`: Validates credentials, strips embedded `user:pass@` out of `jdbc_url` for PostgreSQL JDBC compatibility, injects credentials into `py_url` for Scrapy `psycopg`, and masks all secret values.
  2. `Stage 1 (rss-collect)`: Runs `java -jar ... --spring.main.web-application-type=none --earthpulse.collection.mode=SCHEDULED` (applies Flyway `V1..V8` migrations, seeds curated publisher catalog on fresh DBs, and collects RSS/Atom/API feeds).
  3. `Stage 2 (scrapy-crawl)`: Runs bounded permitted HTML crawling (`python -m crawler.scheduling.runner --mode ALL --max-articles 15 --timeout 90`, `continue-on-error: true`).
  4. `Stage 3 (process-drain)`: Runs standalone `java -jar ... --earthpulse.processing.mode=SCHEDULED` to drain all pending RSS and Scrapy items into `processed_articles`.
- **Failure Isolation & Self-Healing:**
  - Crashed worker leases (`publisher_sources.lease_expires_at`, `collected_articles.processing_lease_expires_at`) automatically expire and are reclaimed on the next run (`CollectionLeaseService.claimDueSources`, `ProcessingLeaseService`).
  - Failed Scrapy crawls (`continue-on-error: true`) do **not** block subsequent Java processing drain.
  - Duplicate articles across overlapping or replayed runs are rejected idempotently via `(publisher_id, url_hash)`, `(publisher_id, content_fingerprint)`, and `ON CONFLICT DO NOTHING`.
- **Manual Recovery Dispatch:** Run `.github/workflows/news-collector.yml` via `workflow_dispatch` with optional `batch_size`, `max_duration_seconds`, and `run_crawler` inputs.
