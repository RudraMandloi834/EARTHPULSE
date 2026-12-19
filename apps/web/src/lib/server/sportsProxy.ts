const SPORTS_PROXY_ROOTS = new Set([
  "spotlight",
]);

const MAX_SPORTS_PATH_SEGMENTS = 2;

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
 * Only the normalized, read-only sports API may pass through this proxy.
 * Every segment is validated so an encoded traversal cannot escape `/sports`.
 */
export function isAllowedSportsPath(segments: string[]): boolean {
  if (segments.length === 0 || segments.length > MAX_SPORTS_PATH_SEGMENTS) return false;
  if (!segments.every(isSafeSegment)) return false;
  const root = segments[0];
  return root !== undefined && SPORTS_PROXY_ROOTS.has(root);
}

export function buildSportsBackendUrl(
  base: string,
  segments: string[],
  search = ""
): string {
  const safePath = segments.map((segment) => encodeURIComponent(segment)).join("/");
  return `${base.replace(/\/+$/, "")}/sports/${safePath}${search}`;
}
