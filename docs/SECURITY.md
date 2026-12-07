# EARTHPULSE — Security

> Security posture, secret-handling rules, and responsible disclosure. This is a public repository; treat everything committed as public forever.

---

## 1. Reporting a vulnerability

Please **do not open a public issue** for an unpatched vulnerability or exposed secret.

Use GitHub's private reporting flow on the repository:

1. Go to the repository on GitHub.
2. **Security** → **Report a vulnerability**.
3. Include affected component, reproduction steps, impact, and any suggested fix.

If private advisories are unavailable, contact the repository owner through their GitHub profile and ask for a private channel. Do not include live secrets in the report; describe their location instead.

We aim to acknowledge reports promptly, but this is a volunteer project without an SLA.

---

## 2. Security principles

1. **Secret zero.** No credentials in source control. Configuration flows through environment variables.
2. **Public/private boundary.** Anything prefixed `NEXT_PUBLIC_` is embedded in browser JavaScript. Server-only keys must never use it.
3. **Least privilege.** The database user should own only the application schema; administrative endpoints should not be publicly reachable.
4. **No fabricated data.** Security and integrity both depend on truthful states; a failure is reported, not hidden behind synthetic data.
5. **Defence in depth.** Validate coordinates, clamp pagination, sanitize errors, restrict CORS, and block SSRF/private ranges in the crawler.

---

## 3. Secret handling

### 3.1 Ignored by Git

`.gitignore` excludes:

- `.env`, `.env.local`, `.env.*.local`, `*.env`
- `*.pem`, `*.key`, `*.cert`
- `node_modules/`, build outputs, caches, logs
- `__pycache__/`, `.venv/`, `.pytest_cache/`
- database dumps (`*.dump`, `*.sql.gz`)

Only `.env.example` templates are tracked.

### 3.2 Variable boundaries

| Server-only (never `NEXT_PUBLIC_`) | Public (safe to expose) |
| :--- | :--- |
| `NEON_DATABASE_URL`, `DATABASE_URL` | `NEXT_PUBLIC_API_BASE_URL` |
| `SPRING_DATASOURCE_*` | `NEXT_PUBLIC_CESIUM_ION_TOKEN` (a public token) |
| `NEBULA_API_KEY`, `RETAIL_GOLD_API_KEY` | — |
| `OPENAQ_API_KEY`, `THENEWSAPI_API_KEY` | — |
| `EARTHPULSE_CRAWLER_*` database/API credentials | — |

### 3.3 Pre-publish audit performed

A repository audit was performed before documentation was published:

- `git ls-files` was checked for tracked `.env`, `.pem`, `.key`, credential, or secret files — **none found** (only `.env.example` templates).
- `.env` is confirmed ignored.
- Git history was searched for common credential patterns (`AKIA`, `ghp_`, `sk_live`, `BEGIN PRIVATE KEY`) and for `.env` files ever added — **no matches found**.
- Tracked files larger than 500 KB were listed; the only one was `apps/web/package-lock.json` (expected).
- No secret values are printed in documentation or terminal summaries.

This is a best-effort scan, not a guarantee. **If you discover a real credential, rotate it immediately** — removing it from a file does not remove it from Git history or from any clone.

### 3.4 If a secret is committed

1. Stop and do not push further.
2. Revoke/rotate the credential at the provider.
3. Remove it from the current files.
4. If it is already pushed, rewrite history with a reviewed tool (for example `git filter-repo`) and coordinate a force-push with all collaborators — or, for a public repo, assume it is compromised and rotate.
5. Document the incident and add a prevention check.

Do not bypass GitHub secret scanning or push protection.

---

## 4. Application security controls

### 4.1 Frontend

- Server-only services live under `src/lib/server/**`; client components must not import them.
- No secrets are passed to client components or serialized into HTML.
- External links use safe attributes where applicable.
- The WebGL fallback prevents a broken canvas from exposing errors.
- User preferences stay in `localStorage`/`sessionStorage`; they are sent statelessly and are not stored server-side.

### 4.2 API

- Input validation: coordinate bounds, enum normalization, pagination clamps.
- Parameterized SQL/JPA queries; no string-concatenated SQL with user input.
- Structured error responses; no stack traces or connection strings.
- CORS is explicit via `CORS_ALLOWED_ORIGINS` (default `http://localhost:3000`), not wildcard.
- Rate/politeness controls on outbound providers.
- Actuator exposure is limited to `health,info,metrics`.

### 4.3 Database

- Local Compose binds PostgreSQL to `127.0.0.1` and uses a non-default port (`5433`).
- Cloud connections use TLS (`sslmode=require`).
- Flyway migrations are the only schema authority; `ddl-auto: validate`.
- Use a dedicated, least-privilege database role in production.

### 4.4 Crawler

- `robots.txt` obeyed; per-publisher crawl delays.
- Honest `EarthPulseBot/1.0` user-agent; no IP rotation, proxy evasion, or CAPTCHA solving.
- SSRF protection blocks loopback, RFC 1918, and cloud-metadata ranges; only `http`/`https` and ports 80/443 are permitted by default.
- Response-size and redirect limits; request timeouts.
- No full article bodies stored.
- Optional API key for the operations server; bind to `127.0.0.1` by default.

### 4.5 CI/CD

- GitHub Actions normalizes and masks database URLs/credentials.
- Secrets are read from repository secrets, not hardcoded in workflow files.
- CI runs tests and builds; it does not deploy automatically.
- Concurrency guards prevent overlapping collection runs.

---

## 5. Known security limitations

- **No authentication/authorization** on application or administrative endpoints. Collection/processing/publisher mutation endpoints must be protected by a proxy, private network, or added auth before public exposure.
- **Public API surface** includes `POST /collection/trigger`, `POST /processing/trigger`, and publisher mutation endpoints. Do not expose them directly.
- **In-process caches** are per instance; cache poisoning is not a shared-cache risk, but stale reads are possible until TTL.
- **Optional providers** may receive coordinates/queries; review their privacy terms before production use.
- **No formal threat model, penetration test, or SAST/DAST pipeline** is included.
- **No dependency-vulnerability gate** in CI; run `npm audit`, Maven dependency checks, and `pip-audit` as part of your release process.
- **Git history** is public; assume any accidentally committed value is compromised even after removal.

---

## 6. Secure deployment checklist

- [ ] `.env` and `.env.local` are not tracked.
- [ ] No server-only key uses `NEXT_PUBLIC_*`.
- [ ] CORS lists only the real web origin.
- [ ] Database uses TLS and a least-privilege role.
- [ ] Administrative endpoints are private or authenticated.
- [ ] GitHub secrets are configured; no credentials in workflow YAML.
- [ ] Dependency audits are run.
- [ ] Provider keys are rotated if exposure is suspected.
- [ ] Error responses do not leak internals.
- [ ] Backups and restore are tested.

---

## 7. Supported versions

There is no formal support window. Security fixes target the current `main` branch. Pin and update dependencies as part of normal maintenance.
