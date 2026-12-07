/**
 * Bounded-timeout, bounded-retry HTTP JSON client for external weather providers.
 * Never retries client/auth/quota errors (400, 401, 403, 404, 422, 429) and never exposes secrets.
 */

export type FetchLike = (input: string | URL, init?: RequestInit) => Promise<Response>;

const NON_RETRYABLE_STATUSES = new Set([400, 401, 403, 404, 422, 429]);

export class UpstreamHttpError extends Error {
  readonly status: number;
  readonly retryable: boolean;

  constructor(providerName: string, status: number, detail?: string) {
    const safeDetail = detail ? `: ${detail}` : "";
    super(`${providerName} returned HTTP ${status}${safeDetail}`);
    this.name = "UpstreamHttpError";
    this.status = status;
    this.retryable = !NON_RETRYABLE_STATUSES.has(status) && (status >= 500 || status === 408);
  }
}

export interface HttpFetchOptions {
  providerName: string;
  timeoutMs?: number;
  maxRetries?: number;
  retryDelayMs?: number;
  headers?: Record<string, string>;
  fetchImpl?: FetchLike;
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

export async function fetchJsonWithRetry<T = unknown>(
  url: string,
  options: HttpFetchOptions
): Promise<T> {
  const {
    providerName,
    timeoutMs = 8000,
    maxRetries = 1,
    retryDelayMs = 250,
    headers = {},
    fetchImpl = globalThis.fetch,
  } = options;

  let lastError: unknown = null;

  for (let attempt = 0; attempt <= maxRetries; attempt++) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);

    try {
      const response = await fetchImpl(url, {
        method: "GET",
        headers: {
          Accept: "application/json",
          "User-Agent": "EARTHPULSE/1.0 (Earth Intelligence Platform)",
          ...headers,
        },
        cache: "no-store",
        signal: controller.signal,
      });

      clearTimeout(timer);

      if (!response.ok) {
        const err = new UpstreamHttpError(providerName, response.status);
        if (!err.retryable || attempt >= maxRetries) {
          throw err;
        }
        lastError = err;
        await sleep(retryDelayMs * (attempt + 1));
        continue;
      }

      const rawText = await response.text();
      if (!rawText || !rawText.trim()) {
        throw new Error(`${providerName} returned an empty response body`);
      }

      try {
        return JSON.parse(rawText) as T;
      } catch {
        throw new Error(`${providerName} returned invalid JSON`);
      }
    } catch (err: unknown) {
      clearTimeout(timer);
      if (err instanceof UpstreamHttpError && !err.retryable) {
        throw err;
      }
      if (err instanceof Error && err.name === "AbortError") {
        lastError = new Error(`${providerName} request timed out after ${timeoutMs}ms`);
      } else {
        lastError = err;
      }
      if (attempt < maxRetries) {
        await sleep(retryDelayMs * (attempt + 1));
        continue;
      }
      throw lastError;
    }
  }

  throw lastError instanceof Error
    ? lastError
    : new Error(`${providerName} request failed`);
}
