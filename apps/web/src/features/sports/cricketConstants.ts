import type { CricketMatchFormat, CricketTab } from "./cricketTypes";

/**
 * Cricket Centre constants.
 *
 * Earthpulse Sports is a dedicated cricket intelligence centre. There are no
 * other sport options, no multi-sport selectors and no fixture/demo records in
 * this module.
 */

export const CRICKET_CENTRE_PATH = "/sports/cricket";

export const CRICKET_EVENTS_PATH = "/api/v1/cricket/events";

/** Cricket-only navigation. "series" is presented as Competitions. */
export const CRICKET_TABS: CricketTab[] = [
  { id: "overview", label: "Overview" },
  { id: "live", label: "Live" },
  { id: "upcoming", label: "Upcoming" },
  { id: "results", label: "Results" },
  { id: "series", label: "Competitions" },
];

export const CRICKET_FORMATS: CricketMatchFormat[] = [
  "Test",
  "ODI",
  "T20",
  "T20I",
  "Domestic T20",
  "List A",
  "First-Class",
];

export const CRICKET_INDIA_CATEGORY_OPTIONS: Array<{
  value: string;
  label: string;
}> = [
  { value: "", label: "All India" },
  { value: "MENS_INTERNATIONAL", label: "Men's Int'l" },
  { value: "WOMENS_INTERNATIONAL", label: "Women's Int'l" },
  { value: "YOUTH_U19", label: "India U19" },
  { value: "INDIA_A", label: "India A" },
  { value: "DOMESTIC_INDIA", label: "Domestic" },
  { value: "FRANCHISE_INDIA", label: "IPL / WPL" },
];

export type CricketQuickCategoryId =
  | ""
  | "NATIONAL_TEAMS"
  | "MENS_INTERNATIONAL"
  | "WOMENS_INTERNATIONAL"
  | "U19_INDIA_A"
  | "DOMESTIC"
  | "FRANCHISE";

export const CRICKET_QUICK_CATEGORY_OPTIONS: Array<{
  id: CricketQuickCategoryId;
  label: string;
  testId: string;
}> = [
  { id: "", label: "All categories", testId: "all" },
  { id: "NATIONAL_TEAMS", label: "National Teams", testId: "national" },
  { id: "MENS_INTERNATIONAL", label: "Men's International", testId: "mens-intl" },
  { id: "WOMENS_INTERNATIONAL", label: "Women's International", testId: "womens-intl" },
  { id: "U19_INDIA_A", label: "U19 / India A", testId: "u19-a" },
  { id: "DOMESTIC", label: "Domestic", testId: "domestic" },
  { id: "FRANCHISE", label: "Franchise", testId: "franchise" },
];

export const CRICKET_MATCH_STATUS_OPTIONS: Array<{
  value: string;
  label: string;
}> = [
  { value: "", label: "All states" },
  { value: "LIVE", label: "Live / Active" },
  { value: "SCHEDULED", label: "Upcoming" },
  { value: "COMPLETED", label: "Completed" },
  { value: "ABANDONED", label: "Abandoned" },
  { value: "CANCELLED", label: "Cancelled" },
  { value: "POSTPONED", label: "Postponed" },
  { value: "NO_RESULT", label: "No Result" },
];

export const CRICKET_RESULT_OUTCOME_OPTIONS: Array<{
  value: "" | "COMPLETED" | "ABANDONED" | "CANCELLED" | "NO_RESULT";
  label: string;
}> = [
  { value: "", label: "All results" },
  { value: "COMPLETED", label: "Completed" },
  { value: "ABANDONED", label: "Abandoned" },
  { value: "CANCELLED", label: "Cancelled" },
  { value: "NO_RESULT", label: "No Result" },
];

export const CRICKET_SCOPE_OPTIONS: Array<{
  value: string;
  label: string;
}> = [
  { value: "", label: "All levels" },
  { value: "INTERNATIONAL", label: "International" },
  { value: "DOMESTIC", label: "Domestic" },
  { value: "FRANCHISE", label: "Franchise / League" },
];

export const CRICKET_CATEGORY_OPTIONS: Array<{
  value: string;
  label: string;
}> = [
  { value: "", label: "All categories" },
  { value: "MENS", label: "Men's" },
  { value: "WOMENS", label: "Women's" },
  { value: "YOUTH", label: "U19 / Youth" },
];

export type CricketIstDatePreset = "today" | "tomorrow" | "next7" | "last7";

export const CRICKET_IST_DATE_PRESETS: Array<{
  id: CricketIstDatePreset;
  label: string;
}> = [
  { id: "today", label: "Today (IST)" },
  { id: "tomorrow", label: "Tomorrow (IST)" },
  { id: "next7", label: "Next 7 days" },
  { id: "last7", label: "Last 7 days" },
];

export const CRICKET_UPCOMING_BUCKETS: Array<{
  id: "all" | "today" | "tomorrow" | "next7" | "later";
  label: string;
}> = [
  { id: "all", label: "All upcoming" },
  { id: "today", label: "Today (IST)" },
  { id: "tomorrow", label: "Tomorrow (IST)" },
  { id: "next7", label: "Next 7 days" },
  { id: "later", label: "Later fixtures" },
];

export const CRICKET_SCORECARD_UNAVAILABLE_TEXT =
  "A verified scorecard is not available for this match yet. Detailed batting and bowling figures appear only when the connected cricket data source supplies them.";

export const CRICKET_SCORECARD_DETAIL_GAP_TEXT =
  "Extras, fall of wickets and partnerships are not supplied for this match. Earthpulse does not estimate or invent them.";

export const CRICKET_STANDINGS_UNAVAILABLE_TEXT =
  "A verified standings table is not available for this competition yet. No league table is estimated or fabricated.";

export const CRICKET_COMMENTARY_UNAVAILABLE_TEXT =
  "Ball-by-ball commentary is not available on the connected cricket data plan, so no commentary feed is displayed.";

export const CRICKET_PLAYING_XI_UNAVAILABLE_TEXT =
  "Confirmed playing XIs are not supplied for this match yet. No line-up is estimated.";

export const CRICKET_OVER_BY_OVER_UNAVAILABLE_TEXT =
  "Ball-by-ball and over-by-over delivery data are not supplied on the connected cricket data plan. Only provider-confirmed innings overs and bowler overs are shown.";

export const CRICKET_SCORE_GRAPH_UNAVAILABLE_TEXT =
  "Verified innings totals or player figures are not available to chart for this match. No estimates are drawn.";
