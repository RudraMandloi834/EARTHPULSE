/**
 * News Text & Excerpt Sanitization Utilities
 *
 * Ensures publisher headlines and summaries never expose raw HTML tags,
 * unescaped HTML entities, CMS read-more boilerplate, or debug markers.
 */

const NAMED_ENTITIES: Record<string, string> = {
  amp: "&",
  lt: "<",
  gt: ">",
  quot: '"',
  apos: "'",
  nbsp: " ",
  rsquo: "’",
  lsquo: "‘",
  rdquo: "”",
  ldquo: "“",
  mdash: "—",
  ndash: "–",
  hellip: "…",
  middot: "·",
  copy: "©",
  reg: "®",
  trade: "™",
};

export function decodeHtmlEntities(input: string): string {
  let out = input;
  // Decode up to two passes in case double-escaped entities exist (e.g. &amp;rsquo;)
  for (let pass = 0; pass < 2; pass++) {
    const next = out
      .replace(/&#(\d+);/g, (_, code) => {
        const num = Number.parseInt(code, 10);
        return Number.isFinite(num) && num > 0 && num <= 0x10ffff
          ? String.fromCodePoint(num)
          : "";
      })
      .replace(/&#x([0-9a-fA-F]+);/g, (_, hex) => {
        const num = Number.parseInt(hex, 16);
        return Number.isFinite(num) && num > 0 && num <= 0x10ffff
          ? String.fromCodePoint(num)
          : "";
      })
      .replace(/&([a-zA-Z]+);/g, (full, name: string) => {
        const mapped = NAMED_ENTITIES[name.toLowerCase()];
        return mapped !== undefined ? mapped : full;
      });
    if (next === out) break;
    out = next;
  }
  return out;
}

export function sanitizeNewsText(raw?: string | null): string {
  if (!raw || typeof raw !== "string") return "";

  let cleaned = decodeHtmlEntities(raw);
  // Strip any residual or decoded HTML tags
  cleaned = cleaned.replace(/<[^>]*>/g, " ");
  // Decode entities revealed after tag stripping
  cleaned = decodeHtmlEntities(cleaned);
  // Remove RSS / CMS boilerplate tails
  cleaned = cleaned
    .replace(/The post .*? appeared first on .*$/gi, "")
    .replace(/\[\s*(&hellip;|\.\.\.|…)\s*\]/g, "…")
    .replace(/\b(Continue reading|Read more)\b\s*[:\-…]*\s*$/gi, "")
    .replace(/\s+/g, " ")
    .trim();

  return cleaned;
}

export function extractPublisherSummary(
  summary?: string | null,
  maxChars = 220
): string {
  const clean = sanitizeNewsText(summary);
  if (!clean) return "";
  if (clean.length <= maxChars) return clean;
  const slice = clean.slice(0, maxChars);
  const lastSpace = slice.lastIndexOf(" ");
  return `${(lastSpace > 80 ? slice.slice(0, lastSpace) : slice).trim()}…`;
}

const TECHNICAL_ERROR_PATTERNS: RegExp[] = [
  /\b[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\b/i,
  /\b(request[_\s-]?id|trace[_\s-]?id|correlation[_\s-]?id|req_[a-z0-9]+|gha-\d+(?:-\d+)?)\b/i,
  /\b(ECONNREFUSED|ECONNRESET|ETIMEDOUT|ENOTFOUND|ERR_[A-Z_]+|JDBC|SQLSTATE|PostgreSQL|Hibernate)\b/i,
  /\b(https?:\/\/|jdbc:|postgresql:\/\/|localhost:\d+|127\.0\.0\.1)\S*/i,
  /\b([A-Za-z]+Exception|TypeError|ReferenceError|SyntaxError|NetworkError|AbortError)\b/,
  /\bat\s+[A-Za-z0-9_$.]+\s+\([^)]+:\d+:\d+\)/,
  /\b(HTTP\s+[45]\d{2}|status\s*(?:code)?\s*[:=]?\s*[45]\d{2}|Failed to fetch|Load failed|socket hang up)\b/i,
];

/**
 * Prevents raw UUIDs, request IDs, stack traces, internal URLs, or low-level
 * connection errors from leaking into user-facing cards while preserving clean messages.
 */
export function sanitizeUserFacingErrorMessage(
  rawError?: string | null,
  fallbackMessage = "Live data temporarily unavailable"
): string {
  if (!rawError || typeof rawError !== "string") return fallbackMessage;
  const cleaned = sanitizeNewsText(rawError);
  if (!cleaned) return fallbackMessage;

  if (TECHNICAL_ERROR_PATTERNS.some((pattern) => pattern.test(cleaned))) {
    return fallbackMessage;
  }

  return cleaned;
}
