const CRICKET_PROXY_ROOTS = new Set([
  "matches",
  "live",
  "series",
  "competitions",
  "standings",
  "players",
  "events",
]);

const MAX_CRICKET_PATH_SEGMENTS = 3;

function isSafeSegment(segment: string): boolean {
  return (
    segment.length > 0 &&
    segment !== "." &&
    segment !== ".." &&
    !segment.includes("/") &&
    !segment.includes("\\") &&
    !/[\u0000-\u001F\u007F]/.test(segment)
  );
}

/**
 * Only the normalized, read-only cricket API may pass through this proxy.
 * Every segment is validated so an encoded traversal cannot escape `/cricket`.
 */
export function isAllowedCricketPath(segments: string[]): boolean {
  if (segments.length === 0 || segments.length > MAX_CRICKET_PATH_SEGMENTS) return false;
  if (!segments.every(isSafeSegment)) return false;
  const root = segments[0];
  return root !== undefined && CRICKET_PROXY_ROOTS.has(root);
}

export function buildCricketBackendUrl(
  base: string,
  segments: string[],
  search = ""
): string {
  const safePath = segments.map((segment) => encodeURIComponent(segment)).join("/");
  return `${base.replace(/\/+$/, "")}/cricket/${safePath}${search}`;
}
