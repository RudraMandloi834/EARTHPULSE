/**
 * Phase 13E / 13N — Personalized News Intelligence: User Preferences Persistence
 *
 * Implements versioned browser localStorage persistence for user topic interests,
 * canonical Phase 13M categories, preferred geographic regions/countries/cities,
 * and personalization toggle state, following the Midnight Orbit 2.0 architecture.
 */

export type NewsInterest =
  | "POLITICS"
  | "FINANCE"
  | "ECONOMY"
  | "TECH"
  | "GEOPOLITICS"
  | "DISASTER"
  | "ENVIRONMENT"
  | "SCIENCE"
  | "HEALTH";

export type ProcessingCategoryId =
  | "POLITICS_GOVERNMENT"
  | "BUSINESS_ECONOMY"
  | "BANKING_FINANCE"
  | "TECHNOLOGY_AI"
  | "SCIENCE_SPACE"
  | "HEALTH"
  | "ENVIRONMENT_CLIMATE"
  | "DISASTERS_ACCIDENTS"
  | "GEOPOLITICS_DEFENSE"
  | "ENERGY_INFRASTRUCTURE"
  | "EDUCATION"
  | "SPORTS"
  | "ENTERTAINMENT"
  | "CRIME_PUBLIC_SAFETY";

export interface UserNewsPreferences {
  version: number;
  enabled: boolean;
  interests: NewsInterest[];
  preferredCategories?: ProcessingCategoryId[];
  preferredCountries?: string[];
  preferredRegions?: string[];
  preferredCities?: string[];
  lastUpdated?: string;
}

export const PREFERENCES_STORAGE_KEY = "earthpulse_news_preferences_v1";
export const PREFERENCES_CHANGED_EVENT = "earthpulse:news_preferences_changed";

export interface InterestDefinition {
  id: NewsInterest;
  label: string;
  categoryName: string;
}

export interface CategoryPreferenceDefinition {
  id: ProcessingCategoryId;
  label: string;
}

export const SUPPORTED_INTERESTS: InterestDefinition[] = [
  { id: "POLITICS", label: "Politics & Government", categoryName: "Government, Elections, Policy" },
  { id: "FINANCE", label: "Finance & Banking", categoryName: "Markets, Central Banks, Currencies" },
  { id: "ECONOMY", label: "Business & Economy", categoryName: "Trade, Inflation, Industry" },
  { id: "TECH", label: "Technology & AI", categoryName: "AI, Hardware, Cyber, Software" },
  { id: "GEOPOLITICS", label: "Geopolitics", categoryName: "Diplomacy, Defense, Treaties" },
  { id: "DISASTER", label: "Disasters & Emergencies", categoryName: "Earthquakes, Storms, Crisis" },
  { id: "ENVIRONMENT", label: "Environment & Climate", categoryName: "Climate, Clean Energy, Ecology" },
  { id: "SCIENCE", label: "Science & Space", categoryName: "Space Flight, Physics, Research" },
  { id: "HEALTH", label: "Public Health", categoryName: "Epidemiology, Healthcare, Medicine" },
];

export const CANONICAL_CATEGORIES: CategoryPreferenceDefinition[] = [
  { id: "POLITICS_GOVERNMENT", label: "Politics & Govt" },
  { id: "BUSINESS_ECONOMY", label: "Business & Economy" },
  { id: "BANKING_FINANCE", label: "Banking & Finance" },
  { id: "TECHNOLOGY_AI", label: "Technology & AI" },
  { id: "SCIENCE_SPACE", label: "Science & Space" },
  { id: "HEALTH", label: "Health" },
  { id: "ENVIRONMENT_CLIMATE", label: "Climate & Environment" },
  { id: "DISASTERS_ACCIDENTS", label: "Disasters & Safety" },
  { id: "GEOPOLITICS_DEFENSE", label: "Geopolitics & Defense" },
  { id: "ENERGY_INFRASTRUCTURE", label: "Energy & Infra" },
  { id: "EDUCATION", label: "Education" },
  { id: "SPORTS", label: "Sports" },
  { id: "ENTERTAINMENT", label: "Entertainment" },
  { id: "CRIME_PUBLIC_SAFETY", label: "Crime & Law" },
];

export const VALID_INTEREST_SET: Set<NewsInterest> = new Set(
  SUPPORTED_INTERESTS.map((item) => item.id)
);

export const VALID_CATEGORY_SET: Set<ProcessingCategoryId> = new Set(
  CANONICAL_CATEGORIES.map((item) => item.id)
);

const MAX_GEO_ENTRIES = 15;

export const DEFAULT_PREFERENCES: UserNewsPreferences = {
  version: 1,
  enabled: false,
  interests: [],
};

function sanitizeCategoryList(raw: unknown): ProcessingCategoryId[] | undefined {
  if (!Array.isArray(raw)) return undefined;
  const out: ProcessingCategoryId[] = [];
  const seen = new Set<string>();
  for (const item of raw) {
    if (typeof item === "string") {
      const clean = item.trim().toUpperCase() as ProcessingCategoryId;
      if (VALID_CATEGORY_SET.has(clean) && !seen.has(clean)) {
        seen.add(clean);
        out.push(clean);
      }
    }
  }
  return out.length > 0 ? out : undefined;
}

function sanitizeCountryList(raw: unknown): string[] | undefined {
  if (!Array.isArray(raw)) return undefined;
  const out: string[] = [];
  const seen = new Set<string>();
  for (const item of raw) {
    if (typeof item === "string") {
      const clean = item.trim().toUpperCase();
      if (/^[A-Z]{2}$/.test(clean) && !seen.has(clean)) {
        seen.add(clean);
        out.push(clean);
        if (out.length >= MAX_GEO_ENTRIES) break;
      }
    }
  }
  return out.length > 0 ? out : undefined;
}

function sanitizePlaceList(raw: unknown): string[] | undefined {
  if (!Array.isArray(raw)) return undefined;
  const out: string[] = [];
  const seen = new Set<string>();
  for (const item of raw) {
    if (typeof item === "string") {
      const clean = item.trim().replace(/[<>"'`;{}]/g, "");
      if (clean.length >= 2 && clean.length <= 64) {
        const key = clean.toLowerCase();
        if (!seen.has(key)) {
          seen.add(key);
          out.push(clean);
          if (out.length >= MAX_GEO_ENTRIES) break;
        }
      }
    }
  }
  return out.length > 0 ? out : undefined;
}

/**
 * Loads and validates user news preferences from browser localStorage.
 * Gracefully handles missing, corrupted, or outdated entries.
 */
export function loadUserPreferences(): UserNewsPreferences {
  if (typeof window === "undefined" || !window.localStorage) {
    return { ...DEFAULT_PREFERENCES };
  }

  try {
    const raw = window.localStorage.getItem(PREFERENCES_STORAGE_KEY);
    if (!raw) {
      return { ...DEFAULT_PREFERENCES };
    }

    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== "object") {
      return { ...DEFAULT_PREFERENCES };
    }

    const enabled = typeof parsed.enabled === "boolean" ? parsed.enabled : false;

    // Filter and sanitize stored interests against supported topic registry
    const rawInterests: unknown[] = Array.isArray(parsed.interests) ? parsed.interests : [];
    const validInterests: NewsInterest[] = [];
    const seen = new Set<string>();

    for (const item of rawInterests) {
      if (typeof item === "string") {
        const clean = item.trim().toUpperCase() as NewsInterest;
        if (VALID_INTEREST_SET.has(clean) && !seen.has(clean)) {
          seen.add(clean);
          validInterests.push(clean);
        }
      }
    }

    const result: UserNewsPreferences = {
      version: 1,
      enabled,
      interests: validInterests,
      lastUpdated: typeof parsed.lastUpdated === "string" ? parsed.lastUpdated : undefined,
    };

    const cats = sanitizeCategoryList(parsed.preferredCategories);
    if (cats) result.preferredCategories = cats;

    const countries = sanitizeCountryList(parsed.preferredCountries);
    if (countries) result.preferredCountries = countries;

    const regions = sanitizePlaceList(parsed.preferredRegions);
    if (regions) result.preferredRegions = regions;

    const cities = sanitizePlaceList(parsed.preferredCities);
    if (cities) result.preferredCities = cities;

    return result;
  } catch {
    // Corrupted storage fallback to defaults
    return { ...DEFAULT_PREFERENCES };
  }
}

/**
 * Saves news preferences to localStorage and dispatches a notification event.
 */
export function saveUserPreferences(
  updates: Partial<UserNewsPreferences>
): UserNewsPreferences {
  if (typeof window === "undefined" || !window.localStorage) {
    return { ...DEFAULT_PREFERENCES, ...updates };
  }

  try {
    const current = loadUserPreferences();
    const updatedEnabled =
      typeof updates.enabled === "boolean" ? updates.enabled : current.enabled;

    let updatedInterests: NewsInterest[] = current.interests;
    if (Array.isArray(updates.interests)) {
      const seen = new Set<string>();
      updatedInterests = [];
      for (const item of updates.interests) {
        if (typeof item === "string") {
          const clean = item.trim().toUpperCase() as NewsInterest;
          if (VALID_INTEREST_SET.has(clean) && !seen.has(clean)) {
            seen.add(clean);
            updatedInterests.push(clean);
          }
        }
      }
    }

    const updatedCategories =
      updates.preferredCategories !== undefined
        ? sanitizeCategoryList(updates.preferredCategories)
        : current.preferredCategories;

    const updatedCountries =
      updates.preferredCountries !== undefined
        ? sanitizeCountryList(updates.preferredCountries)
        : current.preferredCountries;

    const updatedRegions =
      updates.preferredRegions !== undefined
        ? sanitizePlaceList(updates.preferredRegions)
        : current.preferredRegions;

    const updatedCities =
      updates.preferredCities !== undefined
        ? sanitizePlaceList(updates.preferredCities)
        : current.preferredCities;

    const result: UserNewsPreferences = {
      version: 1,
      enabled: updatedEnabled,
      interests: updatedInterests,
      lastUpdated: new Date().toISOString(),
    };

    if (updatedCategories) result.preferredCategories = updatedCategories;
    if (updatedCountries) result.preferredCountries = updatedCountries;
    if (updatedRegions) result.preferredRegions = updatedRegions;
    if (updatedCities) result.preferredCities = updatedCities;

    window.localStorage.setItem(PREFERENCES_STORAGE_KEY, JSON.stringify(result));

    // Notify mounted components across the application
    window.dispatchEvent(
      new CustomEvent<UserNewsPreferences>(PREFERENCES_CHANGED_EVENT, {
        detail: result,
      })
    );

    return result;
  } catch {
    return { ...DEFAULT_PREFERENCES, ...updates };
  }
}

export function hasAnySavedPreferences(prefs: UserNewsPreferences): boolean {
  return (
    prefs.interests.length > 0 ||
    (prefs.preferredCategories?.length ?? 0) > 0 ||
    (prefs.preferredCountries?.length ?? 0) > 0 ||
    (prefs.preferredRegions?.length ?? 0) > 0 ||
    (prefs.preferredCities?.length ?? 0) > 0
  );
}

/**
 * Resets preferences to default (empty interests, disabled personalization).
 */
export function resetUserPreferences(): UserNewsPreferences {
  if (typeof window !== "undefined" && window.localStorage) {
    try {
      window.localStorage.removeItem(PREFERENCES_STORAGE_KEY);
      window.dispatchEvent(
        new CustomEvent<UserNewsPreferences>(PREFERENCES_CHANGED_EVENT, {
          detail: DEFAULT_PREFERENCES,
        })
      );
    } catch {
      // ignore storage clear errors
    }
  }
  return { ...DEFAULT_PREFERENCES };
}

/**
 * Toggles an interest on or off in the stored preferences.
 */
export function toggleInterest(interest: NewsInterest): UserNewsPreferences {
  const current = loadUserPreferences();
  const exists = current.interests.includes(interest);
  const nextInterests = exists
    ? current.interests.filter((i) => i !== interest)
    : [...current.interests, interest];

  return saveUserPreferences({
    interests: nextInterests,
  });
}

/**
 * Toggles a canonical Phase 13M category preference on or off.
 */
export function togglePreferredCategory(category: ProcessingCategoryId): UserNewsPreferences {
  const current = loadUserPreferences();
  const prev = current.preferredCategories ?? [];
  const next = prev.includes(category)
    ? prev.filter((c) => c !== category)
    : [...prev, category];

  return saveUserPreferences({
    preferredCategories: next,
  });
}

/**
 * Toggles a preferred ISO-2 country code.
 */
export function togglePreferredCountry(countryCode: string): UserNewsPreferences {
  const clean = countryCode.trim().toUpperCase();
  const current = loadUserPreferences();
  const prev = current.preferredCountries ?? [];
  const next = prev.includes(clean)
    ? prev.filter((c) => c !== clean)
    : [...prev, clean];

  return saveUserPreferences({
    preferredCountries: next,
  });
}

/**
 * Enables or disables personalized ranking mode.
 */
export function setPersonalizationEnabled(enabled: boolean): UserNewsPreferences {
  return saveUserPreferences({ enabled });
}

/**
 * Subscribes to preference changes across window events.
 */
export function subscribeUserPreferences(
  callback: (prefs: UserNewsPreferences) => void
): () => void {
  if (typeof window === "undefined") {
    return () => {};
  }

  const handler = (event: Event) => {
    const custom = event as CustomEvent<UserNewsPreferences>;
    if (custom.detail) {
      callback(custom.detail);
    } else {
      callback(loadUserPreferences());
    }
  };

  const storageHandler = (event: StorageEvent) => {
    if (event.key === PREFERENCES_STORAGE_KEY) {
      callback(loadUserPreferences());
    }
  };

  window.addEventListener(PREFERENCES_CHANGED_EVENT, handler);
  window.addEventListener("storage", storageHandler);

  return () => {
    window.removeEventListener(PREFERENCES_CHANGED_EVENT, handler);
    window.removeEventListener("storage", storageHandler);
  };
}
