import { beforeEach, afterEach, describe, expect, it, vi } from "vitest";
import { fetchFirstPartyFeed } from "@/lib/api";
import {
  consumePrefetchedFirstWindow,
  HOMEPAGE_FEED_PAGE_SIZE,
  prefetchHomepageFirstWindow,
  resetHomepageFeedPrefetchForTest,
} from "./homepageFeedPrefetch";

vi.mock("@/lib/api", () => ({
  fetchFirstPartyFeed: vi.fn(async () => null),
}));

const fetchMock = vi.mocked(fetchFirstPartyFeed);

beforeEach(() => {
  resetHomepageFeedPrefetchForTest();
  fetchMock.mockClear();
  fetchMock.mockResolvedValue(null);
  Object.defineProperty(globalThis, "window", { configurable: true, value: {} });
});

afterEach(() => {
  resetHomepageFeedPrefetchForTest();
  delete (globalThis as { window?: unknown }).window;
  vi.clearAllMocks();
});

describe("homepage first-window prefetch", () => {
  it("starts exactly one 10h request before hydration and hands it to the resolver once", async () => {
    prefetchHomepageFirstWindow();
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledWith({
      size: HOMEPAGE_FEED_PAGE_SIZE,
      timeRange: "10h",
      sortBy: "ranked",
    });
    expect(HOMEPAGE_FEED_PAGE_SIZE).toBe(120);

    const promise = consumePrefetchedFirstWindow("10h");
    expect(promise).not.toBeNull();
    await expect(promise).resolves.toBeNull();

    // Single-use: the mount effect reusing it does not trigger a second request.
    expect(consumePrefetchedFirstWindow("10h")).toBeNull();
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("never reuses the prefetch for a different fallback window", () => {
    prefetchHomepageFirstWindow();
    expect(consumePrefetchedFirstWindow("24h")).toBeNull();
    expect(consumePrefetchedFirstWindow("10h")).not.toBeNull();
  });

  it("expires a stale in-flight prefetch instead of blocking a retry", async () => {
    prefetchHomepageFirstWindow();
    const startedAt = Date.now();
    expect(consumePrefetchedFirstWindow("10h", startedAt + 30_001)).toBeNull();
    // The expired slot is discarded, so a later explicit fetch path is used.
    expect(consumePrefetchedFirstWindow("10h")).toBeNull();
  });

  it("is a no-op during SSR where window is unavailable", () => {
    delete (globalThis as { window?: unknown }).window;
    prefetchHomepageFirstWindow();
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
