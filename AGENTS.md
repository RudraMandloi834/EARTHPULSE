# EARTHPULSE Agent Guidelines (AGENTS.md)

This file contains persistent operating guidance for AI coding agents (including Antigravity and subagents) working in the EARTHPULSE codebase.

---

## 1. Architectural Guardrails

1. **Preserve Established Architecture**:
   - Do not alter the directory boundaries (`apps/web`, `services/api`, `infrastructure/docker`).
   - Keep the frontend and backend independently buildable and deployable.
   - Retain the modular monolith structure in `services/api`; do not break into microservices prematurely.

2. **Inspect Before Modifying**:
   - Always inspect existing files, schemas, and configurations before proposing or making changes.
   - Understand the current phase scope before writing code.

3. **Prefer Small, Reviewable Changes**:
   - Break tasks into clear, logical increments.
   - Do not undertake uncontrolled refactorings or introduce broad dependency rewrites.

4. **Explicit Frontend & Backend Contracts**:
   - Backend APIs must use explicit DTOs/records and standardized HTTP status codes.
   - Path prefixes must adhere to `/api/v1/*`.
   - Any API schema change must be reflected in corresponding frontend TypeScript types.

---

## 2. Integrity & Quality Standards

5. **Write Tests for Meaningful Logic**:
   - Every new controller, service, or critical transformation must include unit or integration tests.
   - In the backend, use `@SpringBootTest` / `MockMvc` or JUnit 5 tests.
   - In the frontend, maintain clean Vitest / React tests for core utilities and components.
   - Do not create empty tests that claim to verify functionality.

6. **Report Actual Test and Build Results**:
   - Never claim a command, test, or build succeeded unless you actually executed it and inspected the exit code and logs.
   - If an error or warning occurs, report it accurately.

7. **Never Invent Real-Time Data**:
   - EARTHPULSE is a high-veracity intelligence platform. Never generate synthetic fake news, simulated disasters, or fabricated flight incidents in production pipelines.
   - In tests, use clearly marked fixture datasets (`test-fixtures/` or Mockito mocks).

---

## 3. Security & Infrastructure Principles

8. **Do Not Hard-Code Credentials**:
   - Secrets, database passwords, and provider API keys must never appear in version-controlled files.
   - Use environment variables via `.env.example` templates.
   - Never expose private backend keys to the frontend via `NEXT_PUBLIC_*`.

9. **Do Not Introduce Unnecessary Infrastructure**:
   - Do not add Redis, Kafka, Kubernetes, or multi-database setups unless a phase explicitly mandates them and workload measurements justify them.
   - In Phase 0–2, PostgreSQL with PostGIS in Docker Compose is the single system of record.

10. **Ask Before Destructive Operations**:
    - Do not run `git reset --hard`, `docker system prune`, or recursive file deletions without explicit user authorization.
