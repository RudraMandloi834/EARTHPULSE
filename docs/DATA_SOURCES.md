# EARTHPULSE — Data Sources and Attribution

> Inventory of every external provider the current code can call. Endpoint URLs, environment variable names, and cache intervals are taken directly from the repository. **Provider terms, quotas, and pricing are not guaranteed** and may change upstream.

## How to read this document

| Marker | Meaning |
| :--- | :--- |
| ✅ **Verified** | Confirmed from this repository's source/config. |
| 🟡 **Project note** | Recorded in this project's env template or docs; not independently re-verified against the provider's current terms. |
| ❓ **Unverified** | Not established from the repository; check the provider directly. |

No secret values are reproduced here. Only environment variable **names** are listed.

---

## 1. Hazard and event sources (Spring Boot ingestion)

These are polled by `services/api` ingestion adapters and stored in the `events` table. All are keyless. Feature: globe event markers, event lists, summaries, and event intelligence.

| Provider | What EARTHPULSE gets | Endpoint | Auth / env | Poll interval | Attribution | Fallback / limitations |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **USGS Earthquake Hazards Program** ✅ | Earthquakes M2.5+ (last day), coordinates, magnitude, depth, review status. | `https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/2.5_day.geojson` | None. `INGESTION_USGS_ENABLED`, `INGESTION_USGS_FEED_URL`, `INGESTION_USGS_POLL_INTERVAL_MS`, `INGESTION_USGS_MIN_MAGNITUDE` | 300 s default | USGS (public domain) | Events keep real timestamps; no synthetic events. Missing magnitude defaults to 0.0 only for uncalibrated minor events. |
| **GDACS** (UN OCHA / European Commission) ✅ | Multi-hazard disaster alerts: earthquakes, cyclones, floods, volcanoes, wildfires; alert level. | `https://www.gdacs.org/gdacsapi/api/events/geteventlist/SEARCH?eventtypes=EQ,TC,FL,VO,WF&alertlevel=green;orange;red` | None. `INGESTION_GDACS_ENABLED`, `INGESTION_GDACS_FEED_URL`, `INGESTION_GDACS_POLL_INTERVAL_MS` | 600 s default | GDACS / UN / EU | Upstream schema changes can drop fields; adapter parses defensively. |
| **NASA EONET v3** ✅ | Open natural events (wildfires, storms, volcanoes, etc.) with geometry and magnitudes. | `https://eonet.gsfc.nasa.gov/api/v3/events?status=open&limit=100` | None. `INGESTION_NASA_EONET_*` | 900 s default | NASA EONET (public domain) | Limited event taxonomy; not a breaking-news feed. |
| **NOAA SWPC** ✅ | Space-weather alerts: geomagnetic storms (G1–G5), radiation storms (S1–S5), radio blackouts (R1–R5). | `https://services.swpc.noaa.gov/products/alerts.json` | None. `INGESTION_NOAA_SWPC_*` | 300 s default | NOAA SWPC (public domain) | Alert text parsing is heuristic; severity is preserved as raw text too. |
| **NOAA NWS** ✅ | Active US severe-weather alerts with polygons and validity windows. | `https://api.weather.gov/alerts/active` | None. `INGESTION_NOAA_NWS_*` | 600 s default | NOAA NWS (public domain) | US-only coverage; polygon centroid is derived, not an official point. |

> 🟡 USGS/GDACS/NASA/NOAA are commonly public-domain or open feeds, but confirm current terms before redistribution.

---

## 2. News content sources

### 2.1 Curated publisher registry (RSS / Atom / official API)

The Java collector seeds **24 candidate publishers**. Each source is policy- and health-checked before activation; some seeds may be disabled or repaired by migrations. The list below is the seed catalogue, not a guarantee that every feed is active at runtime.

| Publisher | Canonical domain | Country | Example feed (from seed catalogue) |
| :--- | :--- | :--- | :--- |
| The Hindu | `thehindu.com` | India | `https://www.thehindu.com/news/national/feeder/default.rss` |
| NDTV News | `ndtv.com` | India | `https://feeds.feedburner.com/ndtvnews-top-stories` |
| India Today | `indiatoday.in` | India | `https://www.indiatoday.in/rss/home` |
| Business Standard | `business-standard.com` | India | `https://www.business-standard.com/rss/economy-policy-102.rss` |
| News18 | `news18.com` | India | `https://www.news18.com/commonfeeds/v1/eng/rss/india.xml` |
| Firstpost | `firstpost.com` | India | `https://www.firstpost.com/commonfeeds/v1/eng/rss/firstpost.xml` |
| Scroll.in | `scroll.in` | India | `https://feeds.feedburner.com/ScrollinArticles.rss` |
| Onmanorama | `onmanorama.com` | India | `https://www.onmanorama.com/news.rss` |
| The Better India | `thebetterindia.com` | India | `https://thebetterindia.com/rss` |
| ABP Live | `abplive.com` | India | `https://news.abplive.com/home/feed` |
| Deccan Herald | `deccanherald.com` | India | `https://www.deccanherald.com/stories.rss` |
| The Indian Express | `indianexpress.com` | India | `https://indianexpress.com/feed/` |
| Hindustan Times | `hindustantimes.com` | India | `https://www.hindustantimes.com/feeds/rss/india-news/rssfeed.xml` |
| Times of India | `timesofindia.indiatimes.com` | India | `https://timesofindia.indiatimes.com/rssfeedstopstories.cms` |
| BBC News | `bbc.com` | United Kingdom | `https://feeds.bbci.co.uk/news/world/rss.xml` |
| Al Jazeera English | `aljazeera.com` | Qatar | `https://www.aljazeera.com/xml/rss/all.xml` |
| Deutsche Welle | `dw.com` | Germany | `https://rss.dw.com/rdf/rss-en-all` |
| France 24 | `france24.com` | France | `https://www.france24.com/en/rss` |
| The Guardian | `theguardian.com` | United Kingdom | `https://www.theguardian.com/world/rss` |
| Sky News | `news.sky.com` | United Kingdom | `https://feeds.skynews.com/feeds/rss/world.xml` |
| NPR News | `npr.org` | United States | `https://feeds.npr.org/1001/rss.xml` |
| CBC News | `cbc.ca` | Canada | `https://www.cbc.ca/cmlink/rss-world` |
| Euronews | `euronews.com` | France | `https://www.euronews.com/rss?format=mrss&level=theme&name=news` |
| South China Morning Post | `scmp.com` | Hong Kong | `https://www.scmp.com/rss/91/feed/` |

**Access rules**
- Java collector: `RSS`, `ATOM`, `OFFICIAL_API`, conditional GET, per-domain politeness, adaptive scheduling.
- Robots/policy: `PublisherSeedCatalog` + `SourcePolicyEngine` + `RobotsPolicyParser`; ineligible sources are not collected.
- Attribution: publisher name and source name are stored on every processed article.
- Limitations: feeds break, change URLs, or return `403`/`404`; the registry records health and disables failing sources. Only headlines, URLs, timestamps, authors, and short excerpts are stored.

### 2.2 Permitted HTML crawl

| Provider | Data | Config | Politeness | Attribution / limits |
| :--- | :--- | :--- | :--- | :--- |
| **The Hindu** ✅ | Headline, canonical URL, published time, author, short excerpt from permitted article pages. | `services/crawler/config/publishers.yaml` (`enabled: true`) | `robots.txt` obeyed; `crawl_delay: 3.0`; max 25 pages / 15 articles per run; honest `EarthPulseBot/1.0` UA; SSRF blocking. | Publisher attribution stored; no full article body. |

The crawler config also contains a disabled local test publisher (`testnewswire.example.com` / loopback), used only for tests.

### 2.3 Optional/legacy news providers

| Provider | What it provides | Endpoint | Auth / env | Politeness / cache | Attribution | Fallback |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **GDELT DOC 2.0** ✅ | Global open-source media monitoring (legacy/secondary path). | `https://api.gdeltproject.org/api/v2/doc/doc` | None. `GDELT_DOC_URL` | Project enforces ≥ 5.2 s between requests, 30 s backoff on 429/plain-text cooldown, 15 min cache. 🟡 | GDELT | Degraded cached response or explicit cooldown state; never synthetic articles. |
| **TheNewsAPI** ✅ | Secondary news provider for failover. | `https://api.thenewsapi.com/v1/news/all` | Optional `THENEWSAPI_API_KEY`; disabled if empty. `THENEWSAPI_ENABLED`, `THENEWSAPI_BASE_URL`, `THENEWSAPI_*` | Project enforces ≥ 350 ms between requests, 60 s cooldown. 🟡 Free tier noted in project env template as ~300 requests/day. | TheNewsAPI | Cleanly disabled when unconfigured; no fabricated items. |

> The first-party PostgreSQL archive is the **primary** news source for Global News. GDELT/TheNewsAPI are not silently substituted when the archive is empty.

---

## 3. Weather and environment sources

| Provider | What EARTHPULSE gets | Endpoint | Auth / env | Cache | Attribution | Fallback / limitations |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Open-Meteo Forecast** ✅ | Temperature, apparent temperature, humidity, wind, precipitation, cloud cover, WMO code, daily forecast, sunrise/sunset. | `https://api.open-meteo.com/v1/forecast` | None. `OPEN_METEO_WEATHER_URL` | 15 min TTL + LRU. | Open-Meteo (required). 🟡 Free for non-commercial use. | Timeouts return a truthful stale/unavailable state. |
| **Open-Meteo Air Quality (CAMS)** ✅ | PM2.5, PM10, European/US AQI, CO, NO₂, SO₂, ozone. | `https://air-quality-api.open-meteo.com/v1/air-quality` | None. `OPEN_METEO_AQ_URL` | 30 min TTL + LRU. | Open-Meteo / CAMS. 🟡 | Model estimates, not ground sensors; UI disclaims this. |
| **Open-Meteo Geocoding** ✅ | Place search with country/admin hierarchy and coordinates. | `https://geocoding-api.open-meteo.com/v1/search` | None. `OPEN_METEO_GEOCODING_URL` | 60 min TTL + LRU; empty results bypass. | Open-Meteo. 🟡 | Fallback heuristic for comma-separated queries; no synthetic places. |
| **RainViewer** ✅ | Precipitation radar frame timeline and XYZ tiles. | `https://api.rainviewer.com/public/weather-maps.json` | None. `RAIN_VIEWER_URL`, `RAIN_VIEWER_ENABLED` | 5 min TTL. | RainViewer (required). 🟡 Free for non-commercial use. | Tile zoom limits; overlay can be disabled. |
| **OpenAQ v3** ✅ | Physical ground-station air-quality observations. | `https://api.openaq.org/v3/locations` | Optional `OPENAQ_API_KEY`. | No synthetic stations; provider cache per weather service. | OpenAQ. 🟡 | Explicitly `DISABLED_NO_API_KEY` without a key. |

---

## 4. Market sources

| Provider | What EARTHPULSE gets | Endpoint | Auth / env | Cache / limits | Attribution | Fallback |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Gold-API** ✅ | Global XAU/XAG spot prices (USD, plus direct INR/GBP/EUR/JPY/SGD/AUD/CAD). | `https://api.gold-api.com/price/XAU`, `.../XAG` | None. | Free tier ≈6 req/s; 30 s TTL; in-flight dedupe. | Gold-API (`https://gold-api.com`). 🟡 | `UNAVAILABLE` if both spot calls fail; no synthetic price. |
| **open.er-api.com** ✅ | USD FX rates for supported currencies. | `https://open.er-api.com/v6/latest/USD` | None. | Daily update; 60 min TTL; in-flight dedupe. | ExchangeRate-API / open.er-api.com. 🟡 | Falls back to the last cached FX rate, labelled stale, or USD-only. |
| **Nebula Metals** ✅ | India city retail gold and national retail silver. | `https://workspace.nebulaapi.com/metals/cities`, `/gold_price?city=…&level=retail`, `/silver_price?city=…&level=retail` | Optional server-only `NEBULA_API_KEY`. | 2 h data TTL, 6 h cities, 5 min 429/auth backoff; manual refresh does **not** bypass TTL. 🟡 Prepaid credits. | Nebula Metals (`https://metals.nebulaapi.com`). | Disabled without key; global spot remains. |
| **India Petroleum API** ✅ | Delhi/Mumbai/Chennai/Kolkata petrol & diesel (PPAC metro table). | `https://india-petroleum-api.vercel.app/v1/cities`, `/v1/prices/latest` | None. | Daily publication; 5 min prices, 6 h cities, 5 min 429 backoff. | Third-party keyless API republishing **PPAC** data. 🟡 Not an official PPAC API. | Fuel card shows `UNAVAILABLE` for unsupported cities/countries; never falls back to Delhi. |
| **France fuel open data** ✅ | National average diesel/SP95 prices and update timestamps. | `https://data.economie.gouv.fr/api/explore/v2.1/catalog/datasets/prix-des-carburants-en-france-flux-instantane-v2/records?...` | None. | 10 min TTL. | `prix-carburants.gouv.fr` / data.economie.gouv.fr. 🟡 | France fuel marked unsupported on failure. |

> Market status is always `OK`, `PARTIAL`, or `UNAVAILABLE`. Stale values are labelled. No invented fallback prices.
>
> Freshness is derived from provider quote/publication timestamps, never from the browser poll interval:
> spot quotes older than 15 min are `STALE`, FX older than 48 h is `STALE`, retail gold/silver older than
> 72 h is `STALE`, and fuel older than 48 h (source) or 72 h (publication date) is `STALE`. A successful
> HTTP 200 without a verifiable timestamp is `LATEST_PUBLISHED`, never `LIVE`. Fuel exposes both the
> publication date (`dataDate`) and the last actual PPAC revision date (`changeDate`); an unchanged
> consecutive daily price is valid data, not an error.
>
> **Bengaluru fuel (investigated, intentionally UNAVAILABLE):** PPAC's official daily RSP table
> covers only Delhi/Mumbai/Chennai/Kolkata. Indian Oil publishes Bengaluru prices only via SMS/app
> per dealer code, explicitly "indicative… prices may vary from outlet to outlet", with no public
> machine-readable feed or reuse licence. Secondary aggregators conflict materially for Bengaluru
> (e.g. petrol ₹110.93 vs ₹111.68/L on adjacent days in Dec 2026) with no verifiable methodology.
> EARTHPULSE therefore keeps Bengaluru petrol/diesel `UNAVAILABLE` rather than substituting a
> Delhi/national figure or scraping an unverifiable source. Revisit only if an OMC/PPAC city-level
> feed with terms permitting reuse becomes available.
>
> **Default city:** when no city/location is supplied for India, the API falls back to Delhi for
> backwards compatibility and sets `selectedCityIsDefault: true` (with `defaultCity`); the UI
> labels this "(default)". A supplied city is always used as-is.
>
> **Monitoring hook:** the market service emits deduplicated `[earthpulse] market_anomaly` warnings
> (at most once per event/city per 15 min) for stale metals/retail/fuel, FX fetch/staleness failures,
> missing spot timestamps, unsupported currencies, and unavailable fuel. Alerting can key off these
> logs or directly off `status` / `stale` / `statusBadge` in `/api/v1/market/pulse`. No external
> monitoring service or paid subscription is required.

---

## 5. Globe imagery and geospatial assets

| Source | Use | Auth / env | Notes |
| :--- | :--- | :--- | :--- |
| **Cesium Ion** ✅ (optional) | High-resolution satellite imagery. | `NEXT_PUBLIC_CESIUM_ION_TOKEN` (optional, public token). | Falls back to token-free imagery when unset. |
| **Esri World Imagery** ✅ | Token-free satellite imagery fallback. | None. | Attribution shown per Cesium provider defaults. Verify Esri terms for your usage. 🟡 |
| **Natural Earth** ✅ | Token-free base imagery fallback. | None. | Public-domain datasets. |
| **CesiumJS static assets** ✅ | Workers, widgets, assets copied into `apps/web/public/cesium/` by `npm run copy-cesium`. | None. | Apache-2.0 CesiumJS. |

---

## 6. Infrastructure data stores

| Store | Role | Notes |
| :--- | :--- | :--- |
| **PostgreSQL 16 + PostGIS 3.4** ✅ | Single system of record: events, publishers, collected/processed articles, runs, intelligence snapshots. | Local Docker on `127.0.0.1:5433`; Neon in cloud. |
| **Neon** ✅ (intended) | Managed PostgreSQL/PostGIS for the web tier. | Server-only `NEON_DATABASE_URL`; pooled TLS connection recommended. |
| **No Redis / Kafka / external queue** ✅ | Not used. | In-process caches + Postgres leases/scheduling coordinate work. |

---

## 7. Legal and attribution summary

- **Publisher content remains the publisher's property.** EARTHPULSE stores headlines, canonical URLs, timestamps, authors, and short excerpts; it does not republish full article bodies.
- **Open-Meteo and RainViewer require attribution** and are described in project notes as free for non-commercial use. Confirm before commercial deployment.
- **USGS, NASA, NOAA** data is generally public domain; still confirm attribution expectations.
- **GDACS** is operated by the UN/EC; follow their terms.
- **GDELT** and **TheNewsAPI** have their own terms and quotas.
- **Nebula Metals** is a paid/credit-based provider; do not assume unlimited use.
- **Cesium Ion / Esri** imagery has separate terms; a Cesium token does not grant rights to all imagery.

If you deploy EARTHPULSE publicly, review every provider's current terms and add the attribution your UI/API responses require.
