# Contributing to EARTHPULSE

Thanks for your interest. EARTHPULSE is a globe-first intelligence platform, and contributions should preserve its core principles: **geographic context, veracity, and a premium visual experience**.

> **License note:** no open-source license has been selected for this repository yet. Public visibility does not grant reuse rights. If you plan to use or redistribute the code, contact the repository owner first. By submitting a contribution, you agree that it may be included in the project under whatever license is later chosen.

---

## 1. Before you start

1. Read [`README.md`](README.md) and [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).
2. Check existing issues/PRs to avoid duplicate work.
3. For large changes, open an issue describing the goal, approach, and affected services first.
4. Keep changes small, reviewable, and consistent with the surrounding code.

---

## 2. Development setup

```bash
git clone https://github.com/RudraMandloi834/EARTHPULSE.git
cd EARTHPULSE
cp .env.example .env
cp apps/web/.env.example apps/web/.env.local
docker compose up -d postgres
```

Then:

```bash
# Frontend
cd apps/web && npm install && npm run dev

# Backend
cd services/api && ./mvnw spring-boot:run

# Crawler
cd services/crawler
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
pytest -q tests
```

Full details and troubleshooting: [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md).

---

## 3. Branch and commit conventions

- Branch from `main`: `feat/<short-name>`, `fix/<short-name>`, `docs/<short-name>`, `perf/<short-name>`, `chore/<short-name>`.
- Write imperative, scoped commit subjects, for example:
  - `feat(news): add location radius filter`
  - `fix(weather): handle Open-Meteo timeout`
  - `docs: add data source inventory`
- Keep unrelated changes in separate commits.
- Do not force-push shared branches.
- Do not commit generated artifacts (`node_modules`, `.next`, `target`, `public/cesium`, `__pycache__`, `.venv`).

---

## 4. Code standards

### Frontend (`apps/web`)

- TypeScript strict; avoid `any`.
- Server-only logic under `src/lib/server/**`.
- Use the Midnight Orbit tokens from [`docs/design-system.md`](docs/design-system.md).
- Preserve globe-first layout, carousel timing, and visual hierarchy unless the task explicitly changes them.
- Add tests for meaningful logic (filters, ranking, caches, reconciliation).
- Run `npm run lint`, `npm test`, and `npm run build`.

### Backend (`services/api`)

- Keep `/api/v1/*` prefixes and explicit DTO records.
- Use structured errors and standard status codes.
- Add forward-only Flyway migrations; never edit an applied migration.
- Add JUnit tests; use Testcontainers for spatial/DB integration.
- Run `./mvnw test` and `./mvnw package -DskipTests`.

### Crawler (`services/crawler`)

- Obey `robots.txt`, crawl delays, and publisher policy.
- Never add proxy rotation, CAPTCHA solving, or evasion.
- Keep SSRF/private-range blocking enabled.
- Store only headlines, canonical URLs, timestamps, authors, and bounded excerpts.
- Add pytest coverage and run `pytest -q tests`.

### Data integrity (non-negotiable)

- **Never fabricate real-time data.** No synthetic events, articles, coordinates, or prices in production paths.
- Tests may use clearly labelled fixtures/mocks.
- Preserve real timestamps and provenance; mark estimated/fallback confidence explicitly.
- An empty or unavailable state is correct when the real data is unavailable.

---

## 5. Pull request checklist

- [ ] The change is scoped and described.
- [ ] Tests added/updated for new logic.
- [ ] `npm run lint`, `npm test`, `npm run build` pass (frontend).
- [ ] `./mvnw test` passes (backend).
- [ ] `pytest -q tests` passes (crawler).
- [ ] `docker compose --env-file .env.example config` passes if infra changed.
- [ ] No secrets, tokens, or real credentials added.
- [ ] No fabricated data or placeholder production responses.
- [ ] Docs updated (`ARCHITECTURE`, `SYSTEM_DESIGN`, `DATA_SOURCES`, `API_REFERENCE`, `DEPLOYMENT`, `SECURITY`, or `README`) when behaviour changes.
- [ ] Screenshots are real captures, not mockups.

CI (`.github/workflows/ci.yml`) runs the backend, frontend, and Compose checks on pushes and PRs to `main`.

---

## 6. Reporting bugs and requesting features

Include:

- What you expected vs what happened.
- Steps to reproduce.
- Browser/OS, Node/Java/Python versions.
- Relevant logs **with secrets redacted**.
- Whether the database/providers were reachable.

For security issues, follow [`SECURITY.md`](SECURITY.md) instead of opening a public issue.

---

## 7. Documentation contributions

- Keep docs accurate to the current code; do not rewrite historical phase reports as if they described today's implementation.
- Use the existing docs structure:
  - `docs/ARCHITECTURE.md` — boundaries and components
  - `docs/SYSTEM_DESIGN.md` — behaviour, caches, jobs
  - `docs/DATA_SOURCES.md` — providers and attribution
  - `docs/API_REFERENCE.md` — endpoints
  - `docs/DEVELOPMENT.md` — setup
  - `docs/DEPLOYMENT.md` — hosting
  - `docs/SECURITY.md` — security posture
- Keep Mermaid diagrams valid and link-checked.

---

## 8. Code of conduct

Be respectful and constructive. Harassment, discrimination, and bad-faith behaviour are not welcome. Assume good intent, critique the code rather than the person, and keep discussions focused on the project.
