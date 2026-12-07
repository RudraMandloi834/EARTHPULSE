# Security Policy

EARTHPULSE is a public repository. Please help keep it safe.

## Reporting a vulnerability

**Do not open a public issue for an unpatched vulnerability or exposed secret.**

Use GitHub's private reporting flow:

1. Open the repository on GitHub.
2. Go to **Security** → **Report a vulnerability**.
3. Provide the affected component, reproduction steps, impact, and a suggested fix.

If private advisories are not available, contact the repository owner through their GitHub profile and ask for a private channel. Never include live credentials in the report — describe their location instead.

## Scope

Relevant areas include:

- Secret exposure in the repository or its history
- Authentication/authorization gaps
- SQL injection or unsafe query construction
- SSRF or private-network access through the crawler
- XSS or unsafe HTML rendering
- Provider credential leakage to the browser
- Database or deployment misconfiguration

## Secret handling

- `.env`, keys, tokens, certificates, and local databases are ignored by Git.
- Server-only keys must never use the `NEXT_PUBLIC_*` prefix.
- If a credential is exposed, **rotate it immediately**. Removing it from a file does not remove it from Git history or existing clones.

## More detail

The full security posture, controls, known limitations, and the pre-publish audit are documented in [`docs/SECURITY.md`](docs/SECURITY.md).

## No SLA

This is a volunteer project without a guaranteed response time. Good-faith reports are appreciated.
