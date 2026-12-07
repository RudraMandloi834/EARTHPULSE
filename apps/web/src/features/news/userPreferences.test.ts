import { describe, it, expect, beforeEach, afterEach, vi } from "vitest";
import {
  loadUserPreferences,
  saveUserPreferences,
  resetUserPreferences,
  toggleInterest,
  setPersonalizationEnabled,
  subscribeUserPreferences,
  PREFERENCES_STORAGE_KEY,
  DEFAULT_PREFERENCES,
} from "./userPreferences";

class LocalStorageMock {
  store: Record<string, string> = {};

  clear() {
    this.store = {};
  }

  getItem(key: string) {
    return this.store[key] ?? null;
  }

  setItem(key: string, value: string) {
    this.store[key] = String(value);
  }

  removeItem(key: string) {
    delete this.store[key];
  }
}

describe("Phase 13E — User News Preferences Persistence", () => {
  let mockStorage: LocalStorageMock;
  const eventListeners = new Map<string, Set<(e: any) => void>>();

  beforeEach(() => {
    mockStorage = new LocalStorageMock();
    eventListeners.clear();

    // Mock browser window and localStorage in node environment
    (globalThis as any).window = {
      localStorage: mockStorage,
      addEventListener: (type: string, listener: any) => {
        if (!eventListeners.has(type)) eventListeners.set(type, new Set());
        eventListeners.get(type)!.add(listener);
      },
      removeEventListener: (type: string, listener: any) => {
        eventListeners.get(type)?.delete(listener);
      },
      dispatchEvent: (event: any) => {
        const set = eventListeners.get(event.type);
        if (set) {
          for (const listener of set) {
            listener(event);
          }
        }
        return true;
      },
    };

    (globalThis as any).CustomEvent = class CustomEvent {
      type: string;
      detail: any;
      constructor(type: string, init?: any) {
        this.type = type;
        this.detail = init?.detail;
      }
    };
  });

  afterEach(() => {
    mockStorage.clear();
    delete (globalThis as any).window;
    delete (globalThis as any).CustomEvent;
    vi.restoreAllMocks();
  });

  it("loads default preferences when localStorage is empty", () => {
    const prefs = loadUserPreferences();
    expect(prefs).toEqual(DEFAULT_PREFERENCES);
    expect(prefs.enabled).toBe(false);
    expect(prefs.interests).toEqual([]);
  });

  it("saves preferences to localStorage and loads them back correctly", () => {
    const saved = saveUserPreferences({
      enabled: true,
      interests: ["TECH", "FINANCE"],
    });

    expect(saved.enabled).toBe(true);
    expect(saved.interests).toEqual(["TECH", "FINANCE"]);

    const loaded = loadUserPreferences();
    expect(loaded.enabled).toBe(true);
    expect(loaded.interests).toEqual(["TECH", "FINANCE"]);
    expect(loaded.version).toBe(1);
    expect(loaded.lastUpdated).toBeDefined();
  });

  it("gracefully recovers from corrupted or invalid JSON in localStorage", () => {
    mockStorage.setItem(PREFERENCES_STORAGE_KEY, "this-is-not-valid-json{{{");
    const prefs = loadUserPreferences();
    expect(prefs).toEqual(DEFAULT_PREFERENCES);
  });

  it("filters out invalid, unsupported, or duplicate interest keys", () => {
    mockStorage.setItem(
      PREFERENCES_STORAGE_KEY,
      JSON.stringify({
        version: 1,
        enabled: true,
        interests: ["TECH", "INVALID_TOPIC", "tech", "HEALTH", "ALL", null, 123],
      })
    );

    const prefs = loadUserPreferences();
    expect(prefs.enabled).toBe(true);
    // Only valid unique uppercase categories: TECH, HEALTH
    expect(prefs.interests).toEqual(["TECH", "HEALTH"]);
  });

  it("resets preferences to default and removes stored item", () => {
    saveUserPreferences({ enabled: true, interests: ["POLITICS"] });
    expect(loadUserPreferences().enabled).toBe(true);

    const reset = resetUserPreferences();
    expect(reset).toEqual(DEFAULT_PREFERENCES);
    expect(loadUserPreferences()).toEqual(DEFAULT_PREFERENCES);
    expect(mockStorage.getItem(PREFERENCES_STORAGE_KEY)).toBeNull();
  });

  it("toggles interest on and off", () => {
    const p1 = toggleInterest("TECH");
    expect(p1.interests).toEqual(["TECH"]);

    const p2 = toggleInterest("FINANCE");
    expect(p2.interests).toEqual(["TECH", "FINANCE"]);

    const p3 = toggleInterest("TECH");
    expect(p3.interests).toEqual(["FINANCE"]);
  });

  it("enables and disables personalization flag", () => {
    expect(loadUserPreferences().enabled).toBe(false);

    setPersonalizationEnabled(true);
    expect(loadUserPreferences().enabled).toBe(true);

    setPersonalizationEnabled(false);
    expect(loadUserPreferences().enabled).toBe(false);
  });

  it("dispatches custom event and triggers subscriber callback", () => {
    const callback = vi.fn();
    const unsubscribe = subscribeUserPreferences(callback);

    saveUserPreferences({ enabled: true, interests: ["DISASTER"] });

    expect(callback).toHaveBeenCalledTimes(1);
    expect(callback).toHaveBeenCalledWith(
      expect.objectContaining({
        enabled: true,
        interests: ["DISASTER"],
      })
    );

    unsubscribe();

    saveUserPreferences({ enabled: false });
    // Callback should not be called again after unsubscribe
    expect(callback).toHaveBeenCalledTimes(1);
  });
});
