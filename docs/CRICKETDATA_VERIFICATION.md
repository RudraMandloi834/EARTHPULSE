# CricketData (CricAPI) Provider Verification — Phase 0

**Provider:** CricketData (cricketdata.org, also branded CricAPI)
**Base URL:** `https://api.cricapi.com/v1`
**Authentication:** `apikey` query parameter (GUID format), e.g. `https://api.cricapi.com/v1/matches?apikey=<GUID>&offset=0`
**Account:** Free signup required to obtain an API key: https://cricketdata.org/signup.aspx (key is a GUID). Without a key, most endpoints are unusable; the terms mention a 5-minute lag without registration and 30 seconds with a key.

## Endpoints (basic / free-plan surface)

All responses share the envelope: `{ "apikey": ..., "status": "success" | "failure", "data": ..., "info": { "hitsToday", "hitsLimit", "credits", "server", "offsetRows", "totalRows", "queryTime" } }`.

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

Notes:
- Pagination: `offset` (default page size 25); `totalRows` in `info` tells how many rows exist.
- **Upcoming fixtures:** no dedicated free endpoint; derive by filtering the `v1/matches` list by `date`/`dateTimeGMT` against the current date.
- **Match details/scorecard:** `v1/match_info` gives match details; scorecards (and squads / ball-by-ball) are **Fantasy APIs** and require a paid plan (under the Lifetime Free plan they incur a usage penalty / are not available).

## Free plan (Lifetime Free)

- Price: $0.00/mo (lifetime free tier).
- Quota: **100 hits per day** (1 hit = 1 API call), per API key.
- Paid plans: S $5.99/mo (2000/day), M $12.99/mo (10000/day), L $29.99/mo (100000/day), U unlimited.
- Beyond the daily limit, requests are rejected until the quota resets (daily reset, 24 hours).

## Update timestamps / freshness

- No explicit "last updated" timestamp is provided in the response `info` object.
- The provider states data is "always a few minutes behind real-time".
- Per-item schedule fields: `date` and `dateTimeGMT` (ISO `YYYY-MM-DDTHH:mm:ss`).

## Error format

From the published API specification (apis.io artifacts):

- Success: `{ "status": "success", "data": ..., "info": ... }`
- Failure: HTTP 401 with body `{"status": "failure", "reason": "<human-readable message>"}` (e.g. `Invalid API Key`); missing/invalid `apikey` yields the same.
- The docs do not document a specific quota-exceeded error message; quota exhaustion rejects requests until reset.

## Public display permission — BLOCKER

CricketData's Terms of Use state:

- All materials on the site (flags, logos, graphics, images, etc.) are proprietary to CricketData; none may be modified, copied, reproduced, distributed, republished, downloaded, displayed, etc. without prior written permission.
- "Hot-linking of images we serve is not allowed."
- Access/use of the site is granted only for personal, non-commercial use.

Therefore: do NOT hot-link or display CricketData-provided flags/graphics (e.g. the country flag URLs returned by `v1/countries`) in the EarthPulse platform. Any cricket flag/graphic usage would require explicit written permission from CricketData, which has not been obtained.
