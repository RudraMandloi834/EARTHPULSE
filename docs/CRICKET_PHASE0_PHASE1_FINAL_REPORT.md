# Phase 0 & Phase 1 Final Report — Cricket Centre Phase-Gated Implementation (Phases 0–1 only)

**Date:** 2026-12-11
**Scope executed:** Phase 0 (CricketData provider verification; HD cricket stadium image asset + attribution) and Phase 1 (existing project audit).
**Not executed:** Phase 2 and later (no cricket data integration, no new cricket routes/components, no schema changes, no production data changes).
**Repo state:** no commits, no pushes, no deployments. Working tree contains only new (untracked) files (see §5).

---

## 1. Phase 0.1 — CricketData (CricAPI) provider verification

Sources: provider docs (`https://cricketdata.org/how-to-use-cricket-data-api.aspx`), pricing (`https://cricketdata.org/pricing`), terms of use (`https://cricketdata.org/terms-of-use/`), and the published API specification artifacts (apis.io).

### 1.1 Account, base URL, auth
- Base URL: `https://api.cricapi.com/v1`; auth via `apikey` query parameter (GUID format).
- A free account/key is required (signup: `https://cricketdata.org/signup.aspx`). Without a key, most endpoints are unusable; terms mention 5-minute lag without registration and 30-second lag with a key.

### 1.2 Endpoints available on the free (Lifetime Free) plan

| Endpoint | Purpose | Free plan? |
| --- | --- | --- |
| `v1/countries` | Country list incl. flag URLs | Yes |
| `v1/series` (+ `search` param) | Series list / search | Yes |
| `v1/matches` | All matches list (paginated via `offset`) | Yes |
| `v1/currentMatches` | Current matches (toss decided, no winner yet) | Yes |
| `v1/players` | Player list (paginated) | Yes |
| `v1/series_info` (`id` param) | Detailed series info (match list included) | Yes |
| `v1/match_info` (`id` param) | Detailed match info | Yes |
| `v1/players_info` (`id` param) | Detailed player info | Yes |

- **Upcoming fixtures:** no dedicated free endpoint; derive by filtering the `v1/matches` list by `date`/`dateTimeGMT` against the current date.
- **Scorecard / squads / ball-by-ball:** Fantasy APIs; require a paid plan (under the Lifetime Free plan they incur a usage penalty / are not available).

### 1.3 Free plan and quota
- Plan: **Lifetime Free**, $0.00/mo; quota **100 hits per day** (1 hit = 1 API call), per API key.
- Paid plans: S $5.99/mo (2000/day), M $12.99/mo (10000/day), L $29.99/mo (100000/day), U unlimited.
- Beyond the daily limit, requests are rejected until the quota resets (daily reset, 24 hours).

### 1.4 Update timestamps / freshness
- No explicit "last updated" timestamp in the response `info` object (`info` contains `hitsToday`, `hitsLimit`, `credits`, `server`, `offsetRows`, `totalRows`, `queryTime`).
- Provider states data is "always a few minutes behind real-time".
- Per-item schedule fields: `date` and `dateTimeGMT` (ISO `YYYY-MM-DDTHH:mm:ss`).

### 1.5 Error formats (from published API specification)
- Success: `{ "status": "success", "data": ..., "info": ... }`
- Failure: HTTP 401 with body `{"status": "failure", "reason": "<human-readable message>"}` (e.g. `Invalid API Key`) for missing/invalid `apikey`.
- Quota-exceeded error message is not documented; quota exhaustion rejects requests until reset.

### 1.6 Public display permission — **BLOCKER**
CricketData Terms of Use state:
- All materials on the site (flags, logos, graphics, images, etc.) are proprietary to CricketData; none may be modified, copied, reproduced, distributed, republished, downloaded, displayed, sold, etc. without prior written permission.
- "Hot-linking of images we serve is not allowed."
- Access/use of the site is granted only for personal, non-commercial use.

Therefore: do NOT hot-link or display CricketData-provided flags/graphics (e.g. the country flag URLs returned by `v1/countries`) in the EarthPulse platform. Any cricket flag/graphic usage would require explicit written permission from CricketData, which has not been obtained.

Full details: `docs/CRICKETDATA_VERIFICATION.md`.

---

## 2. Phase 0.2 — HD cricket stadium image asset

Requirement: professional cricket stadium at night, floodlights, green pitch, cinematic, wide (16:9 preferred), ≥1920 px, no watermarks/text/logos/scoreboards, no specific player; legitimate licensed source (Unsplash or similar); verify source/license/dimensions; download original where permitted; store in the project's public assets directory; record attribution in a small asset doc.

### 2.1 Selected asset
- **File:** `cricket-stadium-floodlights.jpg`
- **Stored at:** `apps/web/public/assets/cricket-stadium-floodlights.jpg` (served at `/assets/cricket-stadium-floodlights.jpg`)
- **Source:** Wikimedia Commons, `File:Barsapara Cricket Stadium match under floodlights.jpg`
  - File page: https://commons.wikimedia.org/wiki/File:Barsapara_Cricket_Stadium_match_under_floodlights.jpg
  - Direct file: https://upload.wikimedia.org/wikipedia/commons/8/81/Barsapara_Cricket_Stadium_match_under_floodlights.jpg
- **Creator:** Javs1233 (credit line: "By Mobile")
- **License:** CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0); attribution required (share-alike)
- **Dimensions:** 4096 × 2304 (aspect ratio 1.78 ≈ 16:9; width 4096 ≥ 1920)
- Checksum of stored file matches the downloaded original (md5 `550a54653656a35d7412c2b9a8eaab79`).

### 2.2 Verification performed (on the downloaded original)
- 16:9 / ≥1920 px: confirmed (4096 × 2304).
- Floodlights: file name/description ("match under floodlights"); bright light sources detected in the upper frame region.
- Green pitch: pixel analysis of the lower frame region found the green pitch area (bottom third ≈ 76% green-dominant pixels).
- Time of day: upper frame region predominantly dark (night-like), consistent with floodlit stadium play.

### 2.3 Not verifiable without visual inspection (no OCR/viewer available in the audit environment)
- Whether a specific player is identifiable in the frame (file is described as a "match" under floodlights).
- Presence of watermarks, text, logos, or scoreboards.

### 2.4 Alternatives considered (all verified as properly licensed, none better)
| Candidate | Source | License | Dimensions | Notes |
| --- | --- | --- | --- | --- |
| "Cricket match happening at night under bright stadium lights" | Unsplash | Unsplash License | portrait (1920 × 2560 at 1920 w) | night + bright stadium lights, but not wide/16:9 |
| "A cricket stadium is filled with spectators at night" | Unsplash | Unsplash License | 1920 × 1209 | night, but not 16:9 |
| "Stadium at night time" (Arun Jaitley Stadium, Delhi) | Unsplash | Unsplash License | 1920 × 703 (≈2.73:1) | night + full field/pitch, no floodlights, not 16:9 |
| "File:Sher-e-Bangla National Cricket Stadium at night.jpg" | Wikimedia Commons | CC BY-SA 4.0 | 3264 × 2448 (1.33:1) | night, not 16:9, green pitch not detected |
| "File:Rajiv Gandhi International Cricket Stadium.jpg" | Wikimedia Commons | CC BY 4.0 | 4032 × 3024 (1.33:1) | night match (2025 IPL), green pitch not detected |

Attribution text (suggested, also in the asset doc):

> "Barsapara Cricket Stadium match under floodlights" by Javs1233, Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0).

Full details: `docs/CRICKET_STADIUM_ASSET.md`.

---

## 3. Phase 1 audit — existing project audit (read-only)

### 3.1 Routing structure (apps/web)
Pages:
- `/` → `apps/web/src/app/page.tsx` → `CinematicHomepage`
- `/platform` → `apps/web/src/platform/page.tsx` → `LivePlatformWorkspace`
API routes (all under `/api/v1/*`), all explicit except catch-alls:
- `/api/v1/news` (`countries`, `feed`, `feed/location`, `feed/status`), `/api/v1/news/personalized`, `/api/v1/market/pulse`, `/api/v1/weather` (`point`, `air-quality`, `context`, `geocode`, `ground-stations`, `radar-timeline`), `/api/v1/locations` (`search`, `currency`, `exchange-rate`, `intelligence`, `reverse-geocode`), `/api/v1/ops/collector/trigger`
- Catch-all `/api/v1/[...path]` proxies allow-listed backend prefixes: `events`, `categories`, `news`, `intelligence`, `publishers`, `archive`, `geographic-intelligence`, `ingestion`, `processing`, `collection`, `locations`, `health`
- Fallback `/api/v1/backend/[...path]` for DB-unconfigured deployments
- `next.config.mjs`: no rewrites/redirects (only reactStrictMode, poweredByHeader:false, swcMinify:false, webpack fallbacks)

### 3.2 Homepage entry, Top Stories, Market Pulse, Launch Live Platform CTA, Live Platform nav, overflow menu
- Homepage: `src/app/page.tsx` → `CinematicHomepage` (split-screen: left rail ≈37% with Top Stories + Launch Live Platform CTA; right/main globe stage ≈63% with globe + Market Pulse strip). Testids: `cinematic-homepage`, `homepage-left-rail`, `homepage-globe-stage`, `home-quick-news-link`, `launch-live-platform-btn`.
- "Top Stories": `GlobalPulseSpotlight` (homepage spotlight; testids `home-spotlight-card`, `home-spotlight-headline`, `home-spotlight-loading`, `home-spotlight-fallback`, `home-stale-banner`, `pulse-retry-btn`, etc.). Also a "Top Stories" sort mode in `NewsDrawer` (`sort-mode-ranked-btn`).
- "Market Pulse": `MarketPulseStrip` (client poll every 30 s) mounted in the homepage globe stage; API route `GET /api/v1/market/pulse`; DTOs in `src/features/market/marketPulseTypes.ts`; strip testids `market-pulse-strip`, `market-card-<id>`, `market-status-<id>`, `market-price-<id>`, `market-change-<id>`, `market-stale-badge`, etc.
- "Launch Live Platform" CTA: `CinematicHomepage.tsx` lines ~391–406; `Link href="/platform"`, `data-testid="launch-live-platform-btn"`, label "Launch Live Platform".
- "Live Platform" nav: **no nav link labeled "Live Platform"**; entry points are the CTA (`/platform`) and `home-quick-news-link` (`/platform?panel=news`). Platform route: `/platform` → `LivePlatformWorkspace` (renders `Header`, globe in intelligence mode, drawers: News, Events, Event Intelligence, Environmental detail, Floating story cards, TimeScrubberHUD; deep-link params `panel`, `clusterId`, `country`, `category`).
- Overflow/"More" menu (Header): button `data-testid="navbar-more-btn"`; desktop dropdown `data-testid="navbar-more-menu"` (hidden below md); mobile bottom sheet `data-testid="mobile-more-menu-sheet"`; menu items: Live Events, Event Intelligence, Historical Archive, Geo & Categories, Overview Home (`menu-home-link`), Data Sources. Note: the root layout has no Header; Header is used by the platform workspace.

### 3.3 Shared UI components, global CSS/breakpoints
- Generic UI primitives in `apps/web/src/components/ui/`: `Button.tsx`, `Card.tsx`, `Badge.tsx`, `DarkSelect.tsx`, `ResponsiveSheet.tsx`.
- Domain component dirs: `layout/` (Header, LocationSearch), `globe/` (GlobeContainer, CesiumGlobe, GlobeControls, GlobeLayerControls, GlobePlaceholder, WebGLFallback, FloatingStoryCard, ces…), `home/`, `platform/`, `news/`, `events/`, `intelligence/`, `weather/`, `geo/`, `timeline/`.
- Global CSS: `apps/web/src/styles/globals.css` (design tokens, `.ep-glass-card`, `.ep-gradient-border`, `.ep-btn-primary`, etc.); only media query is `@media (prefers-reduced-motion: reduce)`.
- Breakpoints: Tailwind defaults (sm 640, md 768, lg 1024, xl 1280, 2xl 1536); no `screens` override in `tailwind.config.ts`.

### 3.4 API architecture (backend & server env)
- Frontend client base: same-origin `/api/v1` (`API_BASE_URL = "/api/v1"` in `apps/web/src/lib/api.ts`); fallback proxy path `/api/v1/backend`.
- Next.js route handlers implement news, weather, market pulse, location-intelligence, countries, collector trigger; server-side proxy (`src/lib/server/backendProxy.ts`) targets Spring Boot (`BACKEND_API_URL` or prod default).
- Spring Boot 3.3.5 / Java 21 (`services/api`): versioned REST under `/api/v1/*` (health, events, news, location, weather, ingestion, discovery/first-party feed, personalized, intelligence, geo_category, archive, collection, processing, publishers) + Actuator (`/actuator/health`, `/actuator/info`, `/actuator/metrics`) + root `/`.
- Mutation endpoints under `/api/v1/collection`, `/api/v1/ingestion`, `/api/v1/publishers` require `Authorization: Bearer <EARTHPULSE_ADMIN_API_KEY>` (AdminAuthFilter; mandatory under prod profile).
- First-party news, market pulse, weather, location-intelligence reads are served by Next.js server routes backed by direct Neon/Postgres or external providers (Open-Meteo, RainViewer, Nominatim/BigDataCloud, ExchangeRate-API, Nebula Metals, India Petroleum, Gold-API, France fuel).
- Env: root `.env.example`, `apps/web/.env.example`; server-side only for secrets (never `NEXT_PUBLIC_*`); Next default port 3000; Spring default 8080.

### 3.5 Tests
Frontend (Vitest, 48 files): API/route tests (`proxyRoute`, `weatherRoutes`, `newsRoutes`, `locationRoutes`, `marketPulse`, `ops/collector/trigger`, `smoke`); component/feature tests (globe, news, weather, home, intelligence, styles, etc.). Backend (JUnit 5, 90 files): per-module tests (archive, collection, config, discovery, events, geo_category, health, ingestion, intelligence, location, news, processing, publisher, weather). Crawler: pytest suite in `services/crawler/tests/`.

### 3.6 Docs discrepancies found (pre-existing; not fixed because this phase is audit-only)
- `docs/API_REFERENCE.md`: claims "Authentication is not implemented on any application endpoint", contradicting `AdminAuthFilter`/`EARTHPULSE_ADMIN_API_KEY`.
- `docs/ARCHITECTURE.md` (line 128): sequence diagram says browser → Spring Boot goes via `NEXT_PUBLIC_API_BASE_URL`; code uses same-origin `/api/v1/*` Next route handlers with a server-side proxy via `BACKEND_API_URL`; `NEXT_PUBLIC_API_BASE_URL` is deprecated.

### 3.7 Cricket/sports usage in the frontend
- "CricketData" does not exist in the repo.
- Cricket appears only as a keyword in news-processing keyword lists (`SPORTS` category) and in test fixtures; no sports-specific routes, API clients, or components.

---

## 4. Git status / changed files
No tracked files were modified. New untracked files:
- `apps/web/public/assets/cricket-stadium-floodlights.jpg` (image asset)
- `docs/CRICKETDATA_VERIFICATION.md` (CricketData verification)
- `docs/CRICKET_STADIUM_ASSET.md` (image attribution/verification doc)
- `docs/CRICKET_PHASE0_PHASE1_FINAL_REPORT.md` (this report)

(`apps/web/public/cesium/` is gitignored by design.)

---

## 5. Risks & blockers
1. **CricketData public-display permission: blocker** — do not hot-link/display CricketData flags/graphics; any cricket flag/graphic use requires written permission from CricketData.
2. **CricketData free tier is insufficient for cricket features** (100 hits/day; no scorecards/squads/ball-by-bat; data a few minutes behind real-time) — Phase 2 needs a decision on provider/purchase.
3. **Image asset residual uncertainties** (no OCR/visual inspection): "at night" inferred from dark upper region; no text/logos/scoreboards check; possible match players in frame (not verified).
4. **Pre-existing doc inconsistencies** (API_REFERENCE auth note; ARCHITECTURE sequence diagram) — flagged, not corrected (audit-only phase).
5. **No "Live Platform" nav link** exists; platform is reachable only via CTA links from the homepage.

---

## 6. Proposed future design (Phase 2 — not implemented)

Recommendations (design only):
- Add a cricket data provider integration using a provider whose terms permit use of data/graphics in the platform; CricketData is currently blocked by its Terms of Use for graphics and by its free-tier quota/freshness limits for scorecards.
- Wire cricket into news as a category (keyword lists already contain "cricket") or as a dedicated feature area; keep Phase-gating (no implementation in this phase).
- The selected stadium image is available at `/assets/cricket-stadium-floodlights.jpg` if a cricket-themed visual is needed.
