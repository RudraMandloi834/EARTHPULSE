# Continuous News Collection, Live Homepage Updates & Importance Ranking — Completion Report

## 1. Collector Cadence & GitHub Actions Schedule

**Workflow File:** `.github/workflows/news-collector.yml`
- **Schedule Updated:** Changed cron schedule from `7,37 * * * *` (~30 minutes) to `*/15 * * * *` (every 15 minutes UTC).
- **Concurrency & Safety Preserved:**
  - Single workflow retained (`earthpulse-news-collector` concurrency group with `cancel-in-progress: false` so scheduled runs never overlap or race).
  - **Stage 1 — Java RSS/API Collection:** Bounded (`COLLECTION_BATCH_SIZE: '30'`, `COLLECTION_MAX_DURATION_SECONDS: '240'`, `timeout-minutes: 5`), honoring per-domain throttling, source policies, conditional `ETag`/`Last-Modified` backoff, and continuing healthy feeds if any source fails.
  - **Stage 2 — Bounded Scrapy Crawl:** `continue-on-error: true`, `timeout-minutes: 3`, `--mode ALL --max-articles 15 --timeout 90`, respecting `robots.txt` and permitted-publisher policy gates.
  - **Stage 3 — Processing Drain:** Drains newly collected RSS and Scrapy items into `processed_articles` (`PROCESSING_BATCH_SIZE: '200'`, `PROCESSING_MAX_DURATION_SECONDS: '180'`, `timeout-minutes: 4`).

---

## 2. Homepage Feed Refresh & Cache Strategy

### A. Short-TTL Cache & Watermark Invalidation (`apps/web/src/lib/server/firstPartyNewsService.ts`)
- Reduced public HTTP CDN/cache headers from `public, max-age=15, s-maxage=30, stale-while-revalidate=60` to **`public, max-age=0, s-maxage=15, must-revalidate`** on feed routes (`PUBLIC_FEED_CACHE_CONTROL`) and **`public, max-age=0, s-maxage=10, must-revalidate`** on status routes (`PUBLIC_STATUS_CACHE_CONTROL`).
- Eliminated `stale-while-revalidate=60` so browsers always revalidate (`cache: "no-store"` in `fetchFirstPartyFeed`) and CDN edges hold unpersonalized public payloads for at most 15 seconds.
- Retained `10s` status caching and `15s` in-process neutral feed caching with `5s` lightweight SQL watermark invalidation (`COUNT(*)`, `MAX(processed_at)`, `MAX(started_at)`), plus `private, no-store, max-age=0` on personalized responses.

### B. Visibility & Focus-Aware First-Party Polling (`apps/web/src/components/home/CinematicHomepage.tsx`)
- Polls `/api/v1/news/feed?size=60&timeRange=7d&sortBy=ranked` (falling back to `30d` only when `0` items) every **`60,000ms` (`HOMEPAGE_POLL_INTERVAL_MS`)** via Vercel-to-Neon routes while visible.
- Pauses timer completely when `document.visibilityState === "hidden"`.
- Refreshes immediately when the tab returns to `"visible"` (`visibilitychange`) or regains `focus`.
- Single-flight lock (`inFlightRef`) and `800ms` simultaneous-event deduplication guard prevent duplicate requests when `visibilitychange` and `window.focus` fire back-to-back.
- Automatic background refreshes skip Render backend health/event polling (`if (isBackground) return;`).
- Cleans up intervals, event listeners, and `AbortController` requests on unmount.
- Preserves existing valid articles and surfaces an honest stale-refresh notice (`refreshFailed`) if a background poll fails.

---

## 3. Event-Level Trending, Importance Ranking & Live Injection

**Engine File:** `apps/web/src/features/news/liveFeedReconciliation.ts`
**UI Component:** `apps/web/src/components/home/GlobalPulseSpotlight.tsx`

### A. Deduplication & Same-Event Clustering
- `normalizeCarouselArticleUrl`: Strips `http`/`https` differences, `www.`, fragments, trailing slashes, and tracking parameters (`utm_*`, `fbclid`, `gclid`, `mc_cid`, `mc_eid`, `ref`, `source`, `igshid`).
- `deduplicateCarouselArticles`: Removes duplicates by both `id` and normalized canonical URL.
- `groupArticlesByEvent`: Groups multi-article coverage of the same event via matching `clusterId`, matching `correlatedEvent.eventId`, or strong headline lexical token overlap (preserving numeric tokens and rejecting conflicting figures so distinct incidents are never merged solely by country/category).
- **Anti-Inflation Safeguards:**
  - Multiple URLs from the same publisher domain count as **1 independent source**.
  - Wire-syndicated clones (`Reuters:`, `PTI:`, `ANI:`, `AFP:`, `AP:`, etc.) never inflate independent source counts.
  - Selects the best non-syndicated high-trust representative headline and exposes up to 3 alternative outlet links via the interactive `N outlets` toggle (`data-testid="spotlight-outlets-btn"`).

### B. Deterministic Evidence-Based Ranking Formula (`computeCarouselImportanceScore`, `0..1`)
Uses strictly observable archive signals (zero fabricated views/clicks/trending velocity):
1. **Recency & Freshness (`0.01..0.34`)**: Decays cleanly across `1h / 2h / 4h / 6h / 12h / 24h / 48h / 72h / 168h+`.
2. **Independent Coverage (`0.03..0.24`)**: Scales across `1` (`0.03`), `2` (`0.11`), `3` (`0.16`), `4` (`0.20`), and `5+` (`0.24`) non-syndicated independent outlets.
3. **Publisher Reliability (`0..0.14`)**: Derived from `publisherReliabilityScore / 100`.
4. **Event Severity & Intelligence Category (`0..0.28`)**: Scaled `eventImpactScore` / `correlatedEvent` match (`0..0.16`), metadata-backed `Breaking`/`ESCALATING`/`EMERGING` bonus (`0..0.10`), and hazard/macro category weight (`DISASTERS_ACCIDENTS`, `GEOPOLITICS_DEFENSE`, `ENERGY_INFRASTRUCTURE`, `HEALTH`, `ENVIRONMENT_CLIMATE`, etc.).
5. **Global Event vs. Minor Local Guard**: `-0.08` for single-source uncorroborated `LOCAL` items without disaster/geopolitics severity or event impact, `+0.05` for national/cluster/corroborated events; optional `+0.04..0.14` regional boost only when a user selects a geographic preference.

### C. Story Mix Diversification & Non-Disruptive Safe Injection
- **Carousel Pool Cap:** `25` stories (`DEFAULT_MAX_CAROUSEL_STORIES`).
- **Balanced Mix (`selectBalancedCarouselMix`):** Keeps top-tier global/corroborated/breaking events anchored while throttling over-concentration past `3` stories per country or `4` per category and excess minor single-source local items.
- **Safe Headline Transition (`GlobalPulseSpotlight`):** `6,000ms` auto-rotation (`GLOBAL_PULSE_INTERVAL_MS`), Previous/Next, Pause/Resume, sliding dot navigation, reduced-motion support, and zero automatic globe camera changes. Newly arrived stories stage cleanly in `pendingQueue` without replacing the active headline mid-read and inject seamlessly on the next safe transition.
- **Honest Labels & Freshness:** Shows `Top Stories`, `Major Event`, `Developing`, and verified `Breaking` (strictly metadata-gated), plus real `Feed updated <time>` (`home-feed-last-updated`) and honest delayed/stale banner (`home-stale-banner`) if collection/refresh fails. Never fabricates audience view counts or fake live counters.

---

## 4. Verification Results

- **Workflow YAML Check:** `.github/workflows/news-collector.yml` parsed cleanly (`*/15 * * * *`).
- **Frontend Unit Tests (`npm --prefix /home/kuber/earthpulse/EARTHPULSE/apps/web test`):** **27 test files passed, 308 tests passed, 0 failed** (including `liveFeedReconciliation.test.ts`, `CinematicHomepage.test.ts`, and cache invalidation tests in `newsRoutes.test.ts`).
- **Frontend ESLint & Production Build:** `npm --prefix /home/kuber/earthpulse/EARTHPULSE/apps/web run lint` (**0 warnings/errors**) and `npm --prefix /home/kuber/earthpulse/EARTHPULSE/apps/web run build` succeeded cleanly (`/`, `/platform`).
- **Python Crawler Suite (`services/crawler/.venv/bin/pytest -q`):** **52 passed in 1.26s**.
- **Java Backend Collector & First-Party Feed Suites (`./mvnw -B test -Dtest="Collection*,FirstParty*,PersonalizedDiscoveryServiceTest"`):** **52 tests run, 0 failures, 0 errors**.
- **Live Browser Verification (`http://localhost:3000/`):**
  - Live Neon API returned `200`, `60` candidates, `Cache-Control: public, max-age=0, s-maxage=15, must-revalidate`.
  - Homepage desktop (`1440×900`) & mobile (`390×844`) rendered real top story (`"Pilot rescued after US fighter jet downed in Strait of Hormuz"`, `MAJOR EVENT`, `4 outlets`, `01 / 25`, `Feed updated Just now`) with zero console/page errors and zero horizontal overflow.
  - Regression suite (`verify_homepage_and_platform.mjs`) and live polling/injection simulation confirmed: background tab pause (`0` fetches while hidden), single deduplicated refresh on synchronous `visibilitychange` + `focus`, UTM duplicate collapsed cleanly (`20 -> 21`), active headline undisturbed while reading until transition, stale banner preserving stories on refresh error, and non-inflated multi-source outlet grouping (`4 outlets` live metadata + unit-tested additional coverage links).

---

## 5. Known Publisher & Hosting Limitations

- **GitHub Actions Cron Scheduling Jitter:** GitHub Actions `*/15 * * * *` triggers in UTC may experience several minutes of runner queue variance during peak platform load.
- **Upstream Publisher Latency:** Stories can only enter EARTHPULSE after upstream publishers publish them to RSS/API/permitted HTML pages, `robot` & rate-limit rules permit retrieval, and Stage 3 drains them into PostgreSQL.
- **Edge CDN Shared TTL (`15s`):** Public feed responses allow up to `15s` CDN caching (`s-maxage=15, must-revalidate`) to protect free-tier Neon PostgreSQL compute from concurrent client bursts.
