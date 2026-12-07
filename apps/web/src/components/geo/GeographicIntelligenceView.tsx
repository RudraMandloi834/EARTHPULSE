"use client";

import React, { useState, useEffect, useCallback } from "react";
import {
  Globe,
  Layers,
  MapPin,
  TrendingUp,
  ShieldAlert,
  Radio,
  Building,
  Compass,
  AlertCircle,
  ExternalLink,
  ChevronRight,
  Info,
  CheckCircle2,
  Clock,
  Sparkles,
  Star,
} from "lucide-react";
import {
  loadUserPreferences,
  saveUserPreferences,
  subscribeUserPreferences,
  UserNewsPreferences,
} from "@/features/news/userPreferences";
import {
  fetchGlobalCoverage,
  fetchCountryCoverage,
  fetchRegionCoverage,
  fetchCityCoverage,
  fetchCategoriesDetail,
  fetchCategoryCoverage,
  fetchRegionalIntelligence,
  GeographicCoverageDto,
  CountryCoverageDto,
  RegionCoverageDto,
  CityCoverageDto,
  CategoryInfoDetailDto,
  CategoryCoverageDto,
  RegionalIntelligenceDto,
  RegionalEventDto,
} from "@/lib/api";

export interface GeographicIntelligenceViewProps {
  onSelectCoordinates?: (coords: { lat: number; lon: number; heightKm: number; eventId?: string }) => void;
}

export function GeographicIntelligenceView({ onSelectCoordinates }: GeographicIntelligenceViewProps) {
  const [subTab, setSubTab] = useState<"coverage" | "categories" | "dossier">("coverage");
  const [isLoading, setIsLoading] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);

  // Coverage State
  const [globalCoverage, setGlobalCoverage] = useState<GeographicCoverageDto | null>(null);
  const [countryCoverages, setCountryCoverages] = useState<CountryCoverageDto[]>([]);
  const [selectedCountryCode, setSelectedCountryCode] = useState<string>("IN");
  const [regionCoverages, setRegionCoverages] = useState<RegionCoverageDto[]>([]);
  const [cityCoverages, setCityCoverages] = useState<CityCoverageDto[]>([]);

  // Category State
  const [categories, setCategories] = useState<CategoryInfoDetailDto[]>([]);
  const [selectedCategoryId, setSelectedCategoryId] = useState<string>("POLITICS_GOVERNMENT");
  const [selectedCategoryCoverage, setSelectedCategoryCoverage] = useState<CategoryCoverageDto | null>(null);
  const [isLoadingCategory, setIsLoadingCategory] = useState<boolean>(false);

  // Regional Dossier State
  const [dossierRegionId, setDossierRegionId] = useState<string>("IN");
  const [dossier, setDossier] = useState<RegionalIntelligenceDto | null>(null);
  const [isLoadingDossier, setIsLoadingDossier] = useState<boolean>(false);
  const [preferences, setPreferences] = useState<UserNewsPreferences>(loadUserPreferences);

  useEffect(() => {
    return subscribeUserPreferences(setPreferences);
  }, []);

  const isRegionFollowed = (d: RegionalIntelligenceDto): boolean => {
    if (d.regionType === "COUNTRY" && d.countryCode) {
      return (preferences.preferredCountries ?? []).includes(d.countryCode.toUpperCase());
    }
    if (d.regionType === "CITY") {
      return (preferences.preferredCities ?? []).some(
        (c) => c.toLowerCase() === d.name.toLowerCase()
      );
    }
    return (preferences.preferredRegions ?? []).some(
      (r) => r.toLowerCase() === d.name.toLowerCase()
    );
  };

  const toggleFollowDossierRegion = (d: RegionalIntelligenceDto) => {
    if (d.regionType === "COUNTRY" && d.countryCode) {
      const code = d.countryCode.toUpperCase();
      const prev = preferences.preferredCountries ?? [];
      const next = prev.includes(code) ? prev.filter((c) => c !== code) : [...prev, code];
      saveUserPreferences({ preferredCountries: next, enabled: true });
    } else if (d.regionType === "CITY") {
      const prev = preferences.preferredCities ?? [];
      const exists = prev.some((c) => c.toLowerCase() === d.name.toLowerCase());
      const next = exists
        ? prev.filter((c) => c.toLowerCase() !== d.name.toLowerCase())
        : [...prev, d.name];
      saveUserPreferences({ preferredCities: next, enabled: true });
    } else {
      const prev = preferences.preferredRegions ?? [];
      const exists = prev.some((r) => r.toLowerCase() === d.name.toLowerCase());
      const next = exists
        ? prev.filter((r) => r.toLowerCase() !== d.name.toLowerCase())
        : [...prev, d.name];
      saveUserPreferences({ preferredRegions: next, enabled: true });
    }
  };

  // Load Initial Data
  useEffect(() => {
    let isMounted = true;
    async function loadInitial() {
      setIsLoading(true);
      setError(null);
      try {
        const [glob, countries, cats] = await Promise.all([
          fetchGlobalCoverage(),
          fetchCountryCoverage(),
          fetchCategoriesDetail(),
        ]);
        if (isMounted) {
          setGlobalCoverage(glob);
          setCountryCoverages(countries);
          setCategories(cats);
        }
      } catch (err: unknown) {
        if (isMounted) {
          setError(err instanceof Error ? err.message : "Failed to load geographic intelligence");
        }
      } finally {
        if (isMounted) setIsLoading(false);
      }
    }
    loadInitial();
    return () => {
      isMounted = false;
    };
  }, []);

  // Load Regions and Cities when country changes
  useEffect(() => {
    let isMounted = true;
    async function loadSubRegions() {
      if (!selectedCountryCode) return;
      try {
        const [regs, cities] = await Promise.all([
          fetchRegionCoverage(selectedCountryCode),
          fetchCityCoverage(selectedCountryCode),
        ]);
        if (isMounted) {
          setRegionCoverages(regs);
          setCityCoverages(cities);
        }
      } catch (err) {
        console.error("Failed to load sub-regions:", err);
      }
    }
    loadSubRegions();
    return () => {
      isMounted = false;
    };
  }, [selectedCountryCode]);

  // Load Category Coverage Details
  const handleSelectCategory = useCallback(async (catId: string) => {
    setSelectedCategoryId(catId);
    setIsLoadingCategory(true);
    try {
      const cov = await fetchCategoryCoverage(catId);
      setSelectedCategoryCoverage(cov);
    } catch (err) {
      console.error("Failed to load category details:", err);
    } finally {
      setIsLoadingCategory(false);
    }
  }, []);

  // Initial Category details load
  useEffect(() => {
    if (selectedCategoryId && !selectedCategoryCoverage) {
      handleSelectCategory(selectedCategoryId);
    }
  }, [selectedCategoryId, selectedCategoryCoverage, handleSelectCategory]);

  // Load Dossier Details
  const handleLoadDossier = useCallback(async (regionId: string) => {
    setDossierRegionId(regionId);
    setIsLoadingDossier(true);
    try {
      const d = await fetchRegionalIntelligence(regionId);
      setDossier(d);
      setSubTab("dossier");
    } catch (err) {
      console.error("Failed to load regional dossier:", err);
    } finally {
      setIsLoadingDossier(false);
    }
  }, []);

  // Initial Dossier load
  useEffect(() => {
    if (dossierRegionId && !dossier) {
      handleLoadDossier(dossierRegionId);
    }
  }, [dossierRegionId, dossier, handleLoadDossier]);

  return (
    <div className="flex flex-col h-full text-[#F4F7FF] bg-[#0D1422]">
      {/* Disclaimer Banner */}
      <div className="bg-[#080D18]/90 border-b border-[#26344A] px-4 py-2 flex items-center gap-2 text-xs text-[#A5B2C8]">
        <Info className="w-3.5 h-3.5 text-[#38BDF8] shrink-0" />
        <span>
          News coverage volume reflects reporting density and publisher presence, not real-world incident frequency.
        </span>
      </div>

      {/* Sub-tab Navigation */}
      <div className="flex border-b border-[#26344A] bg-[#050711]/85 px-4 pt-2 gap-2 text-xs font-mono">
        <button
          onClick={() => setSubTab("coverage")}
          className={`flex items-center gap-1.5 px-3 py-2 border-b-2 transition-colors ${
            subTab === "coverage"
              ? "border-[#8B5CF6] text-[#38BDF8] font-semibold"
              : "border-transparent text-[#A5B2C8] hover:text-[#F4F7FF]"
          }`}
        >
          <Globe className="w-3.5 h-3.5" />
          Coverage Overview
        </button>
        <button
          onClick={() => setSubTab("categories")}
          className={`flex items-center gap-1.5 px-3 py-2 border-b-2 transition-colors ${
            subTab === "categories"
              ? "border-[#8B5CF6] text-[#38BDF8] font-semibold"
              : "border-transparent text-[#A5B2C8] hover:text-[#F4F7FF]"
          }`}
        >
          <Layers className="w-3.5 h-3.5" />
          14 Categories
        </button>
        <button
          onClick={() => setSubTab("dossier")}
          className={`flex items-center gap-1.5 px-3 py-2 border-b-2 transition-colors ${
            subTab === "dossier"
              ? "border-[#8B5CF6] text-[#38BDF8] font-semibold"
              : "border-transparent text-[#A5B2C8] hover:text-[#F4F7FF]"
          }`}
        >
          <Compass className="w-3.5 h-3.5" />
          Regional Dossier
        </button>
      </div>

      {/* Main Content Area */}
      <div className="flex-1 overflow-y-auto p-4 space-y-4">
        {isLoading && (
          <div className="flex items-center justify-center py-12 text-[#38BDF8] text-sm font-mono animate-pulse">
            <Radio className="w-4 h-4 mr-2 animate-spin" />
            Aggregating geographic and category intelligence...
          </div>
        )}

        {error && (
          <div className="bg-rose-950/40 border border-rose-500/30 rounded p-3 text-rose-300 text-xs flex items-center gap-2">
            <AlertCircle className="w-4 h-4 text-rose-400 shrink-0" />
            <span>{error}</span>
          </div>
        )}

        {/* TAB 1: COVERAGE OVERVIEW */}
        {!isLoading && subTab === "coverage" && (
          <div className="space-y-4">
            {/* Global Metric Cards */}
            {globalCoverage && (
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                <div className="bg-[#080D18]/85 border border-[#26344A] rounded-xl p-2.5">
                  <span className="text-[10px] text-[#A5B2C8] font-mono uppercase tracking-wider block">
                    Processed Articles
                  </span>
                  <span className="text-xl font-bold text-[#38BDF8]">
                    {globalCoverage.totalProcessedArticles.toLocaleString()}
                  </span>
                  <div className="text-[10px] text-[#7C8CA8] mt-0.5">
                    {Math.round(globalCoverage.geographicClassificationCoverage * 100)}% Geotagged
                  </div>
                </div>

                <div className="bg-[#080D18]/85 border border-[#26344A] rounded-xl p-2.5">
                  <span className="text-[10px] text-[#A5B2C8] font-mono uppercase tracking-wider block">
                    Independent Outlets
                  </span>
                  <span className="text-xl font-bold text-[#8B5CF6]">
                    {globalCoverage.distinctIndependentPublishers.toLocaleString()}
                  </span>
                  <div className="text-[10px] text-[#7C8CA8] mt-0.5">Verified Registry</div>
                </div>

                <div className="bg-[#080D18]/85 border border-[#26344A] rounded-xl p-2.5">
                  <span className="text-[10px] text-[#A5B2C8] font-mono uppercase tracking-wider block">
                    Corroborated Incidents
                  </span>
                  <span className="text-xl font-bold text-[#34D399]">
                    {globalCoverage.corroboratedEventCount.toLocaleString()}
                  </span>
                  <div className="text-[10px] text-[#7C8CA8] mt-0.5">Multi-Source Verified</div>
                </div>

                <div className="bg-[#080D18]/85 border border-[#26344A] rounded-xl p-2.5">
                  <span className="text-[10px] text-[#A5B2C8] font-mono uppercase tracking-wider block">
                    Data Freshness
                  </span>
                  <span className="text-base font-bold text-[#38BDF8] flex items-center gap-1 mt-0.5">
                    <span className="w-2 h-2 rounded-full bg-[#34D399] animate-ping inline-block" />
                    {globalCoverage.dataFreshness}
                  </span>
                  <div className="text-[10px] text-[#7C8CA8] mt-0.5">
                    {globalCoverage.breakingEventCount} Breaking Events
                  </div>
                </div>
              </div>
            )}

            {/* Country Selection & Breakdown */}
            <div className="bg-[#080D18]/75 border border-[#26344A] rounded-xl p-3">
              <div className="flex items-center justify-between mb-2">
                <span className="text-xs font-mono font-semibold text-[#38BDF8] flex items-center gap-1.5">
                  <Globe className="w-3.5 h-3.5" />
                  Sovereign Country Coverage
                </span>
                <span className="text-[10px] text-[#A5B2C8] font-mono">
                  {countryCoverages.length} Countries Monitored
                </span>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-3 gap-2">
                {countryCoverages.map((c) => (
                  <div
                    key={c.countryCode}
                    onClick={() => {
                      setSelectedCountryCode(c.countryCode);
                      handleLoadDossier(c.countryCode);
                    }}
                    className={`cursor-pointer p-2 rounded-lg border transition-all ${
                      selectedCountryCode === c.countryCode
                        ? "ep-gradient-border-active border-transparent bg-[#121B2C] text-[#F4F7FF]"
                        : "bg-[#050711]/70 border-[#1B2638] text-[#A5B2C8] hover:border-[#26344A] hover:text-[#F4F7FF]"
                    }`}
                  >
                    <div className="flex items-center justify-between">
                      <span className="font-semibold text-xs flex items-center gap-1">
                        <span className="text-base">{c.countryCode === "IN" ? "🇮🇳" : "🌐"}</span>
                        {c.countryName}
                      </span>
                      <span className="text-[11px] font-mono text-[#38BDF8]">
                        {c.totalArticles} arts
                      </span>
                    </div>
                    <div className="flex items-center justify-between text-[10px] text-[#A5B2C8] mt-1">
                      <span>{c.independentPublishers} publishers</span>
                      <span className="text-[#34D399]">{c.dataFreshness}</span>
                    </div>
                  </div>
                ))}
              </div>
            </div>

            {/* Sub-region (State & City) Coverage */}
            {selectedCountryCode && (
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                {/* States / Provinces */}
                <div className="bg-[#080D18]/75 border border-[#26344A] rounded-xl p-3">
                  <span className="text-xs font-mono font-semibold text-[#38BDF8] flex items-center gap-1.5 mb-2">
                    <Building className="w-3.5 h-3.5" />
                    States & Provinces ({regionCoverages.length})
                  </span>
                  <div className="space-y-1.5 max-h-56 overflow-y-auto pr-1">
                    {regionCoverages.length === 0 ? (
                      <span className="text-xs text-[#7C8CA8] italic">No sub-regions observed.</span>
                    ) : (
                      regionCoverages.map((r) => (
                        <div
                          key={r.regionName}
                          onClick={() => handleLoadDossier(r.regionName)}
                          className="flex items-center justify-between p-1.5 rounded bg-[#050711]/70 hover:bg-[#121B2C] cursor-pointer border border-transparent hover:border-[#26344A] text-xs"
                        >
                          <span className="font-medium text-[#F4F7FF]">{r.regionName}</span>
                          <span className="font-mono text-[#A5B2C8] text-[11px]">
                            {r.totalArticles} articles
                          </span>
                        </div>
                      ))
                    )}
                  </div>
                </div>

                {/* Cities */}
                <div className="bg-[#080D18]/75 border border-[#26344A] rounded-xl p-3">
                  <span className="text-xs font-mono font-semibold text-[#38BDF8] flex items-center gap-1.5 mb-2">
                    <MapPin className="w-3.5 h-3.5" />
                    Municipalities & Cities ({cityCoverages.length})
                  </span>
                  <div className="space-y-1.5 max-h-56 overflow-y-auto pr-1">
                    {cityCoverages.length === 0 ? (
                      <span className="text-xs text-[#7C8CA8] italic">No cities observed.</span>
                    ) : (
                      cityCoverages.map((ct) => (
                        <div
                          key={ct.cityName}
                          onClick={() => handleLoadDossier(ct.cityName)}
                          className="flex items-center justify-between p-1.5 rounded bg-[#050711]/70 hover:bg-[#121B2C] cursor-pointer border border-transparent hover:border-[#26344A] text-xs"
                        >
                          <span className="font-medium text-[#F4F7FF]">{ct.cityName}</span>
                          <div className="flex items-center gap-2">
                            <span className="font-mono text-[#A5B2C8] text-[11px]">
                              {ct.totalArticles} arts
                            </span>
                            {ct.latitude != null && ct.longitude != null && onSelectCoordinates && (
                              <button
                                onClick={(e) => {
                                  e.stopPropagation();
                                  onSelectCoordinates({
                                    lat: ct.latitude!,
                                    lon: ct.longitude!,
                                    heightKm: 80,
                                  });
                                }}
                                className="text-[10px] text-[#38BDF8] hover:text-[#F472D0] font-mono underline"
                              >
                                Fly
                              </button>
                            )}
                          </div>
                        </div>
                      ))
                    )}
                  </div>
                </div>
              </div>
            )}
          </div>
        )}

        {/* TAB 2: CATEGORY INTELLIGENCE */}
        {!isLoading && subTab === "categories" && (
          <div className="space-y-4">
            {/* Category Selector Grid */}
            <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 gap-2">
              {categories.map((cat) => (
                <button
                  key={cat.categoryId}
                  onClick={() => handleSelectCategory(cat.categoryId)}
                  className={`text-left p-2 rounded-lg border transition-all text-xs ${
                    selectedCategoryId === cat.categoryId
                      ? "ep-gradient-border-active border-transparent bg-[#121B2C] text-[#F4F7FF]"
                      : "bg-[#080D18]/80 border-[#1B2638] text-[#A5B2C8] hover:border-[#26344A] hover:text-[#F4F7FF]"
                  }`}
                >
                  <div className="font-semibold truncate">{cat.displayName}</div>
                  <div className="text-[10px] text-[#38BDF8] font-mono mt-0.5">
                    {cat.articleCount} articles
                  </div>
                </button>
              ))}
            </div>

            {/* Selected Category Deep Dive */}
            {isLoadingCategory && (
              <div className="py-8 text-center text-xs font-mono text-[#38BDF8]/80 animate-pulse">
                Loading category distribution metrics...
              </div>
            )}

            {selectedCategoryCoverage && !isLoadingCategory && (
              <div className="ep-gradient-border bg-[#080D18]/85 border border-[#26344A] rounded-xl p-4 space-y-3">
                <div className="flex items-center justify-between border-b border-[#1B2638] pb-2">
                  <div>
                    <h3 className="text-sm font-bold text-[#38BDF8]">
                      {selectedCategoryCoverage.displayName}
                    </h3>
                    <span className="text-[10px] text-[#A5B2C8] font-mono">
                      Classification Confidence: {Math.round(selectedCategoryCoverage.averageConfidence * 100)}%
                    </span>
                  </div>
                  <div className="text-right">
                    <span className="text-base font-bold text-[#F4F7FF]">
                      {selectedCategoryCoverage.totalArticles} Articles
                    </span>
                    <div className="text-[10px] text-[#A5B2C8]">
                      {selectedCategoryCoverage.primaryArticlesCount} Primary · {selectedCategoryCoverage.secondaryArticlesCount} Secondary
                    </div>
                  </div>
                </div>

                {/* Top Keywords */}
                <div>
                  <span className="text-[10px] font-mono text-[#A5B2C8] uppercase tracking-wider block mb-1">
                    Signature Lexicon Keywords
                  </span>
                  <div className="flex flex-wrap gap-1.5">
                    {selectedCategoryCoverage.topKeywords.map((kw) => (
                      <span
                        key={kw}
                        className="bg-[#121B2C] border border-[#26344A] rounded px-2 py-0.5 text-[11px] text-[#F4F7FF]"
                      >
                        {kw}
                      </span>
                    ))}
                  </div>
                </div>

                {/* Geographic Spread */}
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-2">
                  <div className="bg-[#050711]/70 rounded-lg p-2 border border-[#1B2638]">
                    <span className="text-[10px] font-mono text-[#A5B2C8] uppercase tracking-wider block mb-1">
                      Top Sovereign Footprint
                    </span>
                    <div className="space-y-1">
                      {Object.entries(selectedCategoryCoverage.countryDistribution).map(([code, count]) => (
                        <div key={code} className="flex justify-between text-xs">
                          <span className="text-[#F4F7FF]">{code}</span>
                          <span className="font-mono text-[#38BDF8]">{count}</span>
                        </div>
                      ))}
                    </div>
                  </div>

                  <div className="bg-[#050711]/70 rounded-lg p-2 border border-[#1B2638]">
                    <span className="text-[10px] font-mono text-[#A5B2C8] uppercase tracking-wider block mb-1">
                      Regional Density
                    </span>
                    <div className="space-y-1">
                      {Object.entries(selectedCategoryCoverage.regionalDistribution).map(([reg, count]) => (
                        <div key={reg} className="flex justify-between text-xs">
                          <span className="text-[#F4F7FF]">{reg}</span>
                          <span className="font-mono text-[#8B5CF6]">{count}</span>
                        </div>
                      ))}
                    </div>
                  </div>
                </div>
              </div>
            )}
          </div>
        )}

        {/* TAB 3: REGIONAL DOSSIER */}
        {!isLoading && subTab === "dossier" && (
          <div className="space-y-4">
            {isLoadingDossier && (
              <div className="py-8 text-center text-xs font-mono text-[#38BDF8]/80 animate-pulse">
                Loading regional intelligence dossier...
              </div>
            )}

            {dossier && !isLoadingDossier && (
              <div className="ep-gradient-border bg-[#080D18]/85 border border-[#26344A] rounded-xl p-4 space-y-4">
                {/* Dossier Header */}
                <div className="flex items-center justify-between border-b border-[#1B2638] pb-3">
                  <div>
                    <div className="flex items-center gap-2">
                      <h2 className="text-base font-bold text-[#F4F7FF]">{dossier.name}</h2>
                      <span className="bg-[#121B2C] border border-[#8B5CF6]/45 text-[#C4B5FD] text-[10px] font-mono px-2 py-0.5 rounded">
                        {dossier.regionType}
                      </span>
                    </div>
                    <span className="text-[11px] text-[#A5B2C8] font-mono">
                      Data Freshness: <span className="text-[#34D399]">{dossier.dataFreshness}</span>
                    </span>
                  </div>

                  <div className="flex items-center gap-2">
                    <button
                      onClick={() => toggleFollowDossierRegion(dossier)}
                      data-testid="follow-region-btn"
                      className={`text-xs px-2.5 py-1.5 rounded-lg flex items-center gap-1.5 transition-colors font-mono border ${
                        isRegionFollowed(dossier)
                          ? "bg-amber-500/20 border-amber-400/50 text-amber-300"
                          : "bg-[#121B2C] border-[#26344A] text-[#A5B2C8] hover:border-[#8B5CF6]/50 hover:text-[#F4F7FF]"
                      }`}
                    >
                      <Star className={`w-3.5 h-3.5 ${isRegionFollowed(dossier) ? "fill-amber-400 text-amber-400" : ""}`} />
                      {isRegionFollowed(dossier) ? "Following" : "Follow"}
                    </button>

                    {dossier.latitude != null && dossier.longitude != null && onSelectCoordinates && (
                      <button
                        onClick={() =>
                          onSelectCoordinates({
                            lat: dossier.latitude!,
                            lon: dossier.longitude!,
                            heightKm: 120,
                          })
                        }
                        className="ep-btn-primary text-xs px-3 py-1.5 rounded-lg flex items-center gap-1.5 transition-colors font-mono"
                      >
                        <MapPin className="w-3.5 h-3.5" />
                        Locate on Globe
                      </button>
                    )}
                  </div>
                </div>

                {/* Core Metrics Grid */}
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                  <div className="bg-[#050711]/75 p-2 rounded-lg border border-[#1B2638]">
                    <span className="text-[10px] text-[#A5B2C8] font-mono block">Articles Ingested</span>
                    <span className="text-base font-bold text-[#38BDF8]">{dossier.totalArticles}</span>
                  </div>
                  <div className="bg-[#050711]/75 p-2 rounded-lg border border-[#1B2638]">
                    <span className="text-[10px] text-[#A5B2C8] font-mono block">Independent Publishers</span>
                    <span className="text-base font-bold text-[#8B5CF6]">{dossier.independentPublishers}</span>
                  </div>
                  <div className="bg-[#050711]/75 p-2 rounded-lg border border-[#1B2638]">
                    <span className="text-[10px] text-[#A5B2C8] font-mono block">Corroborated Events</span>
                    <span className="text-base font-bold text-[#34D399]">{dossier.corroboratedEvents}</span>
                  </div>
                  <div className="bg-[#050711]/75 p-2 rounded-lg border border-[#1B2638]">
                    <span className="text-[10px] text-[#A5B2C8] font-mono block">Breaking Incidents</span>
                    <span className="text-base font-bold text-rose-300">{dossier.breakingEvents}</span>
                  </div>
                </div>

                {/* Corroboration Breakdown */}
                {Object.keys(dossier.corroborationBreakdown).length > 0 && (
                  <div>
                    <span className="text-[10px] font-mono text-[#A5B2C8] uppercase tracking-wider block mb-1">
                      Corroboration Confidence Distribution
                    </span>
                    <div className="flex flex-wrap gap-2">
                      {Object.entries(dossier.corroborationBreakdown).map(([tier, count]) => (
                        <span
                          key={tier}
                          className="bg-[#121B2C] border border-[#26344A] text-xs px-2 py-0.5 rounded font-mono text-[#38BDF8]"
                        >
                          {tier}: {count}
                        </span>
                      ))}
                    </div>
                  </div>
                )}

                {/* Verified Recent Regional Events */}
                <div>
                  <span className="text-xs font-mono font-semibold text-[#38BDF8] flex items-center gap-1.5 mb-2">
                    <ShieldAlert className="w-3.5 h-3.5" />
                    Verified Regional Incidents ({dossier.recentEvents.length})
                  </span>

                  <div className="space-y-2">
                    {dossier.recentEvents.length === 0 ? (
                      <span className="text-xs text-[#7C8CA8] italic">No localized events in this region.</span>
                    ) : (
                      dossier.recentEvents.map((ev) => (
                        <div
                          key={ev.eventId}
                          className="p-2.5 rounded-lg bg-[#050711]/75 border border-[#1B2638] hover:border-[#8B5CF6]/45 transition-all text-xs space-y-1"
                        >
                          <div className="flex items-start justify-between gap-2">
                            <span className="font-semibold text-[#F4F7FF]">{ev.title}</span>
                            <span
                              className={`text-[10px] font-mono px-1.5 py-0.5 rounded shrink-0 ${
                                ev.corroborationStrength === "STRONG" || ev.corroborationStrength === "HIGHLY_CORROBORATED"
                                  ? "bg-emerald-950/70 border border-emerald-500/40 text-emerald-300"
                                  : "bg-[#121B2C] border border-[#8B5CF6]/45 text-[#C4B5FD]"
                              }`}
                            >
                              {ev.corroborationStrength}
                            </span>
                          </div>

                          <div className="flex items-center justify-between text-[10px] text-[#A5B2C8]">
                            <span>Category: {ev.category}</span>
                            {ev.latitude != null && ev.longitude != null && onSelectCoordinates && (
                              <button
                                onClick={() =>
                                  onSelectCoordinates({
                                    lat: ev.latitude!,
                                    lon: ev.longitude!,
                                    heightKm: 60,
                                    eventId: ev.eventId,
                                  })
                                }
                                className="text-[#38BDF8] hover:text-[#F472D0] font-mono underline"
                              >
                                Fly to Incident
                              </button>
                            )}
                          </div>
                        </div>
                      ))
                    )}
                  </div>
                </div>

                {/* Top Reporting Publishers */}
                {dossier.topPublisherDomains.length > 0 && (
                  <div>
                    <span className="text-[10px] font-mono text-[#A5B2C8] uppercase tracking-wider block mb-1">
                      Active Reporting Outlets
                    </span>
                    <div className="flex flex-wrap gap-1.5">
                      {dossier.topPublisherDomains.map((dom) => (
                        <span
                          key={dom}
                          className="bg-[#050711]/80 border border-[#1B2638] text-[#A5B2C8] text-[11px] px-2 py-0.5 rounded font-mono"
                        >
                          {dom}
                        </span>
                      ))}
                    </div>
                  </div>
                )}
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
