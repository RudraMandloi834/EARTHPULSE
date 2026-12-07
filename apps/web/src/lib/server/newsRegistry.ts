export interface CountryDef {
  code: string;
  name: string;
  subjectTokens: string[];
}

export const REGISTERED_COUNTRIES: readonly CountryDef[] = [
  { code: "IN", name: "India", subjectTokens: ["India", "Indian", "New Delhi"] },
  { code: "US", name: "United States", subjectTokens: ["United States", "American", "Washington"] },
  { code: "GB", name: "United Kingdom", subjectTokens: ["United Kingdom", "Britain", "British", "London"] },
  { code: "JP", name: "Japan", subjectTokens: ["Japan", "Japanese", "Tokyo"] },
  { code: "DE", name: "Germany", subjectTokens: ["Germany", "German", "Berlin"] },
  { code: "FR", name: "France", subjectTokens: ["France", "French", "Paris"] },
  { code: "BR", name: "Brazil", subjectTokens: ["Brazil", "Brazilian", "Brasilia"] },
  { code: "AU", name: "Australia", subjectTokens: ["Australia", "Australian", "Canberra"] },
  { code: "CA", name: "Canada", subjectTokens: ["Canada", "Canadian", "Ottawa"] },
  { code: "ZA", name: "South Africa", subjectTokens: ["South Africa", "South African", "Pretoria"] },
  { code: "ID", name: "Indonesia", subjectTokens: ["Indonesia", "Indonesian", "Jakarta"] },
  { code: "SA", name: "Saudi Arabia", subjectTokens: ["Saudi Arabia", "Saudi", "Riyadh"] },
  { code: "KR", name: "South Korea", subjectTokens: ["South Korea", "Korean", "Seoul"] },
  { code: "UA", name: "Ukraine", subjectTokens: ["Ukraine", "Ukrainian", "Kyiv"] },
  { code: "IL", name: "Israel", subjectTokens: ["Israel", "Israeli", "Jerusalem"] },
  { code: "SG", name: "Singapore", subjectTokens: ["Singapore", "Singaporean"] },
  { code: "MX", name: "Mexico", subjectTokens: ["Mexico", "Mexican", "Mexico City"] },
  { code: "EG", name: "Egypt", subjectTokens: ["Egypt", "Egyptian", "Cairo"] },
  { code: "NG", name: "Nigeria", subjectTokens: ["Nigeria", "Nigerian", "Abuja"] },
  { code: "KE", name: "Kenya", subjectTokens: ["Kenya", "Kenyan", "Nairobi"] },
  { code: "IT", name: "Italy", subjectTokens: ["Italy", "Italian", "Rome"] },
  { code: "ES", name: "Spain", subjectTokens: ["Spain", "Spanish", "Madrid"] },
  { code: "CN", name: "China", subjectTokens: ["China", "Chinese", "Beijing"] },
  { code: "RS", name: "Russia", subjectTokens: ["Russia", "Russian", "Moscow"] },
] as const;

const COUNTRY_BY_CODE = new Map<string, CountryDef>(
  REGISTERED_COUNTRIES.map((c) => [c.code.toUpperCase(), c])
);
const COUNTRY_BY_NAME = new Map<string, CountryDef>(
  REGISTERED_COUNTRIES.map((c) => [c.name.toLowerCase(), c])
);

export function resolveRegisteredCountry(raw?: string | null): CountryDef | null {
  if (!raw || !raw.trim()) return null;
  const clean = raw.trim();
  const upper = clean.toUpperCase();
  if (COUNTRY_BY_CODE.has(upper)) {
    return COUNTRY_BY_CODE.get(upper)!;
  }
  const lower = clean.toLowerCase();
  if (COUNTRY_BY_NAME.has(lower)) {
    return COUNTRY_BY_NAME.get(lower)!;
  }
  if (upper === "UK" || lower === "britain" || lower === "england") {
    return COUNTRY_BY_CODE.get("GB") ?? null;
  }
  if (upper === "USA" || upper === "U.S." || upper === "U.S.A.") {
    return COUNTRY_BY_CODE.get("US") ?? null;
  }
  if (upper === "RU" || lower === "russian federation") {
    return COUNTRY_BY_CODE.get("RS") ?? null;
  }
  return null;
}

export interface CategoryDef {
  id: string;
  displayName: string;
  keywords: string[];
}

export const PROCESSING_CATEGORIES: readonly CategoryDef[] = [
  {
    id: "POLITICS_GOVERNMENT",
    displayName: "Politics & Government",
    keywords: [
      "prime minister",
      "parliament",
      "legislation",
      "presidency",
      "supreme court",
      "election",
      "government",
      "minister",
      "senate",
      "congress",
      "cabinet",
      "politics",
      "political",
      "white house",
    ],
  },
  {
    id: "BUSINESS_ECONOMY",
    displayName: "Business & Economy",
    keywords: [
      "economy",
      "business",
      "gdp",
      "tariff",
      "tariffs",
      "manufacturing",
      "commerce",
      "exports",
      "imports",
      "merger",
      "acquisition",
      "corporate",
      "supply chain",
      "retail",
    ],
  },
  {
    id: "BANKING_FINANCE",
    displayName: "Banking & Finance",
    keywords: [
      "central bank",
      "reserve bank",
      "federal reserve",
      "interest rate",
      "banking",
      "finance",
      "stocks",
      "equities",
      "inflation",
      "rupee",
      "dollar",
      "bonds",
      "yields",
      "cryptocurrency",
    ],
  },
  {
    id: "TECHNOLOGY_AI",
    displayName: "Technology & AI",
    keywords: [
      "artificial intelligence",
      "machine learning",
      "semiconductor",
      "microchip",
      "cybersecurity",
      "cyber attack",
      "software",
      "robotics",
      "technology",
      "generative ai",
      "computing",
      "iphone",
      "5g",
      "startup",
    ],
  },
  {
    id: "SCIENCE_SPACE",
    displayName: "Science & Space",
    keywords: [
      "space",
      "satellite",
      "astronomy",
      "astrophysics",
      "telescope",
      "isro",
      "nasa",
      "esa",
      "quantum",
      "science",
      "scientific",
      "mars",
      "lunar",
      "rocket",
    ],
  },
  {
    id: "HEALTH",
    displayName: "Health",
    keywords: [
      "health",
      "medical",
      "hospital",
      "medicine",
      "vaccine",
      "vaccines",
      "disease",
      "virus",
      "clinical trial",
      "pharma",
      "pandemic",
      "doctor",
      "cancer",
    ],
  },
  {
    id: "ENVIRONMENT_CLIMATE",
    displayName: "Environment & Climate",
    keywords: [
      "climate",
      "environment",
      "emissions",
      "carbon",
      "global warming",
      "renewable energy",
      "pollution",
      "wildlife",
      "glacier",
      "deforestation",
      "drought",
      "sustainability",
    ],
  },
  {
    id: "DISASTERS_ACCIDENTS",
    displayName: "Disasters & Accidents",
    keywords: [
      "earthquake",
      "cyclone",
      "hurricane",
      "typhoon",
      "tsunami",
      "flood",
      "floods",
      "wildfire",
      "landslide",
      "disaster",
      "evacuation",
      "rescue",
      "crash",
      "derailment",
    ],
  },
  {
    id: "GEOPOLITICS_DEFENSE",
    displayName: "Geopolitics & Defense",
    keywords: [
      "geopolitics",
      "defense",
      "military",
      "diplomacy",
      "sanctions",
      "missile",
      "treaty",
      "sovereignty",
      "united nations",
      "security council",
      "nato",
      "ceasefire",
      "troops",
    ],
  },
  {
    id: "ENERGY_INFRASTRUCTURE",
    displayName: "Energy & Infrastructure",
    keywords: [
      "crude oil",
      "natural gas",
      "power grid",
      "nuclear",
      "energy",
      "infrastructure",
      "pipeline",
      "railway",
      "highway",
      "refinery",
      "solar park",
      "electricity",
    ],
  },
  {
    id: "EDUCATION",
    displayName: "Education",
    keywords: [
      "education",
      "university",
      "universities",
      "college",
      "school",
      "schools",
      "student",
      "students",
      "scholarship",
      "curriculum",
      "academic",
    ],
  },
  {
    id: "SPORTS",
    displayName: "Sports",
    keywords: [
      "sports",
      "cricket",
      "football",
      "soccer",
      "tennis",
      "olympics",
      "world cup",
      "championship",
      "tournament",
      "stadium",
      "match",
    ],
  },
  {
    id: "ENTERTAINMENT",
    displayName: "Entertainment",
    keywords: [
      "entertainment",
      "cinema",
      "movie",
      "movies",
      "film",
      "hollywood",
      "bollywood",
      "music",
      "concert",
      "streaming",
      "box office",
    ],
  },
  {
    id: "CRIME_PUBLIC_SAFETY",
    displayName: "Crime & Public Safety",
    keywords: [
      "crime",
      "police",
      "arrest",
      "arrested",
      "investigation",
      "fraud",
      "cybercrime",
      "court",
      "verdict",
      "prosecution",
      "homicide",
    ],
  },
] as const;

const CATEGORY_MAP = new Map<string, CategoryDef>(PROCESSING_CATEGORIES.map((c) => [c.id, c]));

const CATEGORY_ALIAS_TO_CANONICAL: Record<string, string> = {
  POLITICS: "POLITICS_GOVERNMENT",
  POLITICS_GOVERNMENT: "POLITICS_GOVERNMENT",
  "POLITICS & GOVT": "POLITICS_GOVERNMENT",
  "POLITICS & GOVERNMENT": "POLITICS_GOVERNMENT",
  GOVERNMENT: "POLITICS_GOVERNMENT",
  ECONOMY: "BUSINESS_ECONOMY",
  BUSINESS: "BUSINESS_ECONOMY",
  BUSINESS_ECONOMY: "BUSINESS_ECONOMY",
  "BUSINESS & ECONOMY": "BUSINESS_ECONOMY",
  FINANCE: "BANKING_FINANCE",
  BANKING_FINANCE: "BANKING_FINANCE",
  "FINANCE & BANKING": "BANKING_FINANCE",
  "BANKING & FINANCE": "BANKING_FINANCE",
  TECH: "TECHNOLOGY_AI",
  TECHNOLOGY: "TECHNOLOGY_AI",
  TECHNOLOGY_AI: "TECHNOLOGY_AI",
  "TECHNOLOGY & AI": "TECHNOLOGY_AI",
  SCIENCE: "SCIENCE_SPACE",
  SPACE: "SCIENCE_SPACE",
  SCIENCE_SPACE: "SCIENCE_SPACE",
  "SCIENCE & SPACE": "SCIENCE_SPACE",
  HEALTH: "HEALTH",
  "PUBLIC HEALTH": "HEALTH",
  ENVIRONMENT: "ENVIRONMENT_CLIMATE",
  CLIMATE: "ENVIRONMENT_CLIMATE",
  ENVIRONMENT_CLIMATE: "ENVIRONMENT_CLIMATE",
  CLIMATE_ENVIRONMENT: "ENVIRONMENT_CLIMATE",
  "CLIMATE & ENVIRONMENT": "ENVIRONMENT_CLIMATE",
  "ENVIRONMENT & CLIMATE": "ENVIRONMENT_CLIMATE",
  DISASTER: "DISASTERS_ACCIDENTS",
  DISASTERS: "DISASTERS_ACCIDENTS",
  DISASTERS_ACCIDENTS: "DISASTERS_ACCIDENTS",
  "DISASTERS & ACCIDENTS": "DISASTERS_ACCIDENTS",
  "DISASTERS & EMERGENCY": "DISASTERS_ACCIDENTS",
  "DISASTERS & SAFETY": "DISASTERS_ACCIDENTS",
  GEOPOLITICS: "GEOPOLITICS_DEFENSE",
  DEFENSE: "GEOPOLITICS_DEFENSE",
  SECURITY: "GEOPOLITICS_DEFENSE",
  CONFLICT: "GEOPOLITICS_DEFENSE",
  GEOPOLITICS_DEFENSE: "GEOPOLITICS_DEFENSE",
  "GEOPOLITICS & DEFENSE": "GEOPOLITICS_DEFENSE",
  WORLD: "GEOPOLITICS_DEFENSE",
  ENERGY: "ENERGY_INFRASTRUCTURE",
  ENERGY_INFRASTRUCTURE: "ENERGY_INFRASTRUCTURE",
  "ENERGY & INFRASTRUCTURE": "ENERGY_INFRASTRUCTURE",
  "ENERGY & INFRA": "ENERGY_INFRASTRUCTURE",
  EDUCATION: "EDUCATION",
  SPORTS: "SPORTS",
  ENTERTAINMENT: "ENTERTAINMENT",
  CRIME: "CRIME_PUBLIC_SAFETY",
  CRIME_PUBLIC_SAFETY: "CRIME_PUBLIC_SAFETY",
  "CRIME & PUBLIC SAFETY": "CRIME_PUBLIC_SAFETY",
  "CRIME & LAW": "CRIME_PUBLIC_SAFETY",
  GENERAL_NEWS: "GENERAL_NEWS",
};

export function canonicalizeCategoryToken(rawCategory?: string | null): string | null {
  if (!rawCategory || !rawCategory.trim()) return null;
  const clean = rawCategory.trim().toUpperCase();
  if (clean === "ALL") return null;
  return CATEGORY_ALIAS_TO_CANONICAL[clean] ?? clean;
}

export function getCategoryDef(rawCategory?: string | null): CategoryDef | null {
  const canonical = canonicalizeCategoryToken(rawCategory);
  if (!canonical) return null;
  return CATEGORY_MAP.get(canonical) ?? null;
}

export function getCategoryDisplayName(rawCategory?: string | null): string {
  const def = getCategoryDef(rawCategory);
  if (def) return def.displayName;
  if (!rawCategory || !rawCategory.trim()) return "General News";
  return rawCategory.trim().toUpperCase() === "GENERAL_NEWS" ? "General News" : rawCategory.trim();
}

export interface CityGeoEntry {
  name: string;
  country: string;
  countryCode: string;
  stateProvince?: string;
  lat: number;
  lon: number;
  aliases: string[];
}

export const KNOWN_CITIES: readonly CityGeoEntry[] = [
  { name: "Mumbai", country: "India", countryCode: "IN", stateProvince: "Maharashtra", lat: 18.922, lon: 72.8347, aliases: ["bombay"] },
  { name: "New Delhi", country: "India", countryCode: "IN", stateProvince: "Delhi", lat: 28.6139, lon: 77.209, aliases: ["delhi", "ncr"] },
  { name: "Bengaluru", country: "India", countryCode: "IN", stateProvince: "Karnataka", lat: 12.9716, lon: 77.5946, aliases: ["bangalore"] },
  { name: "Hyderabad", country: "India", countryCode: "IN", stateProvince: "Telangana", lat: 17.385, lon: 78.4867, aliases: ["cyberabad"] },
  { name: "Chennai", country: "India", countryCode: "IN", stateProvince: "Tamil Nadu", lat: 13.0827, lon: 80.2707, aliases: ["madras"] },
  { name: "Kolkata", country: "India", countryCode: "IN", stateProvince: "West Bengal", lat: 22.5726, lon: 88.3639, aliases: ["calcutta"] },
  { name: "Ahmedabad", country: "India", countryCode: "IN", stateProvince: "Gujarat", lat: 23.0225, lon: 72.5714, aliases: [] },
  { name: "Pune", country: "India", countryCode: "IN", stateProvince: "Maharashtra", lat: 18.5204, lon: 73.8567, aliases: [] },
  { name: "Jaipur", country: "India", countryCode: "IN", stateProvince: "Rajasthan", lat: 26.9124, lon: 75.7873, aliases: [] },
  { name: "Lucknow", country: "India", countryCode: "IN", stateProvince: "Uttar Pradesh", lat: 26.8467, lon: 80.9462, aliases: [] },
  { name: "Bhubaneswar", country: "India", countryCode: "IN", stateProvince: "Odisha", lat: 20.2961, lon: 85.8245, aliases: ["bhubaneshwar"] },
  { name: "Kochi", country: "India", countryCode: "IN", stateProvince: "Kerala", lat: 9.9312, lon: 76.2673, aliases: ["cochin"] },
  { name: "Thiruvananthapuram", country: "India", countryCode: "IN", stateProvince: "Kerala", lat: 8.5241, lon: 76.9366, aliases: ["trivandrum"] },
  { name: "Gurugram", country: "India", countryCode: "IN", stateProvince: "Haryana", lat: 28.4595, lon: 77.0266, aliases: ["gurgaon"] },
  { name: "London", country: "United Kingdom", countryCode: "GB", stateProvince: "England", lat: 51.5072, lon: -0.1276, aliases: [] },
  { name: "New York", country: "United States", countryCode: "US", stateProvince: "New York", lat: 40.7128, lon: -74.006, aliases: ["nyc"] },
  { name: "Washington", country: "United States", countryCode: "US", stateProvince: "District of Columbia", lat: 38.9072, lon: -77.0369, aliases: ["washington d.c.", "washington dc"] },
  { name: "San Francisco", country: "United States", countryCode: "US", stateProvince: "California", lat: 37.7749, lon: -122.4194, aliases: [] },
  { name: "Los Angeles", country: "United States", countryCode: "US", stateProvince: "California", lat: 34.0522, lon: -118.2437, aliases: [] },
  { name: "Tokyo", country: "Japan", countryCode: "JP", lat: 35.6762, lon: 139.6503, aliases: ["tokio"] },
  { name: "Paris", country: "France", countryCode: "FR", lat: 48.8566, lon: 2.3522, aliases: [] },
  { name: "Berlin", country: "Germany", countryCode: "DE", lat: 52.52, lon: 13.405, aliases: [] },
  { name: "Munich", country: "Germany", countryCode: "DE", lat: 48.1351, lon: 11.582, aliases: ["munchen"] },
  { name: "Singapore", country: "Singapore", countryCode: "SG", lat: 1.3521, lon: 103.8198, aliases: [] },
  { name: "Sydney", country: "Australia", countryCode: "AU", lat: -33.8688, lon: 151.2093, aliases: [] },
  { name: "Dubai", country: "United Arab Emirates", countryCode: "AE", lat: 25.2048, lon: 55.2708, aliases: [] },
  { name: "Kyiv", country: "Ukraine", countryCode: "UA", lat: 50.4501, lon: 30.5234, aliases: ["kiev"] },
  { name: "Seoul", country: "South Korea", countryCode: "KR", lat: 37.5665, lon: 126.978, aliases: [] },
  { name: "Beijing", country: "China", countryCode: "CN", lat: 39.9042, lon: 116.4074, aliases: ["peking"] },
  { name: "Rome", country: "Italy", countryCode: "IT", lat: 41.9028, lon: 12.4964, aliases: ["roma"] },
  { name: "Cairo", country: "Egypt", countryCode: "EG", lat: 30.0444, lon: 31.2357, aliases: [] },
  { name: "Nairobi", country: "Kenya", countryCode: "KE", lat: -1.2921, lon: 36.8219, aliases: [] },
  { name: "Toronto", country: "Canada", countryCode: "CA", lat: 43.6532, lon: -79.3832, aliases: [] },
  { name: "Moscow", country: "Russia", countryCode: "RU", lat: 55.7558, lon: 37.6173, aliases: ["moskva"] },
] as const;

const EXTRA_CITY_ALIAS_GROUPS: readonly string[][] = [
  ["varanasi", "benares", "banaras", "kashi"],
  ["prayagraj", "allahabad"],
  ["kozhikode", "calicut"],
  ["puducherry", "pondicherry"],
  ["mysuru", "mysore"],
  ["mangaluru", "mangalore"],
  ["belagavi", "belgaum"],
  ["hubballi", "hubli"],
  ["vienna", "wien"],
  ["prague", "praha"],
  ["warsaw", "warszawa"],
  ["lisbon", "lisboa"],
  ["florence", "firenze"],
  ["ho chi minh city", "saigon", "hcmc"],
  ["yangon", "rangoon"],
];

const CITY_LOOKUP = new Map<string, CityGeoEntry>();
const CITY_ALIASES = new Map<string, string[]>();

for (const city of KNOWN_CITIES) {
  const all = [city.name.toLowerCase(), ...city.aliases.map((a) => a.toLowerCase())];
  for (const name of all) {
    CITY_LOOKUP.set(name, city);
    CITY_ALIASES.set(name, all);
  }
}

for (const group of EXTRA_CITY_ALIAS_GROUPS) {
  for (const name of group) {
    if (!CITY_ALIASES.has(name)) {
      CITY_ALIASES.set(name, group);
    }
  }
}

export function lookupKnownCity(name?: string | null): CityGeoEntry | null {
  if (!name || !name.trim()) return null;
  return CITY_LOOKUP.get(name.trim().toLowerCase()) ?? null;
}

export function getCityAliases(cityName?: string | null): string[] {
  if (!cityName || !cityName.trim()) return [];
  const lower = cityName.trim().toLowerCase();
  return CITY_ALIASES.get(lower) ?? [lower];
}

export function isValidCoordinatePair(
  lat?: number | null,
  lon?: number | null
): lat is number {
  if (lat == null || lon == null) return false;
  if (!Number.isFinite(lat) || !Number.isFinite(lon)) return false;
  if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return false;
  if (Math.abs(lat) < 0.0001 && Math.abs(lon) < 0.0001) return false;
  return true;
}

export function haversineKm(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const R = 6371.0;
  const toRad = (deg: number) => (deg * Math.PI) / 180.0;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

export function containsWord(text: string, term: string): boolean {
  if (!text || !term) return false;
  const escaped = term.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  const pattern = new RegExp(`(^|[^a-z0-9])${escaped}([^a-z0-9]|$)`, "i");
  return pattern.test(text);
}

export function escapeSqlLike(value: string): string {
  return value.replace(/[\\%_]/g, (ch) => `\\${ch}`);
}
