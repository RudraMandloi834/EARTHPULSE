/**
 * Centralized Globe-First Panel State Machine
 *
 * Guarantees at most one primary overlay is open at a time
 * (NONE | LOCATION_SEARCH | LOCATION | GLOBAL_NEWS | SECONDARY_MENU | LAYERS),
 * preventing overlapping drawers/popovers/search suggestions,
 * managing mobile bottom-sheet detents cleanly, and handling Escape / Reset.
 */

export type PrimaryPanel =
  | "NONE"
  | "LOCATION_SEARCH"
  | "LOCATION"
  | "GLOBAL_NEWS"
  | "STORY_CLUSTER"
  | "SECONDARY_MENU"
  | "LAYERS";

export type SecondaryTool =
  | "NONE"
  | "EVENT_INTEL"
  | "EVENTS"
  | "ARCHIVE"
  | "GEO_CATEGORIES"
  | "ABOUT";

export type MobileSheetDetent = "collapsed" | "expanded";
export type LocationCardTab = "weather" | "news";

export interface PanelMachineState {
  activePanel: PrimaryPanel;
  secondaryTool: SecondaryTool;
  mobileSheetDetent: MobileSheetDetent;
  locationTab: LocationCardTab;
}

export const INITIAL_PANEL_STATE: PanelMachineState = {
  activePanel: "NONE",
  secondaryTool: "NONE",
  mobileSheetDetent: "collapsed",
  locationTab: "weather",
};

export type PanelAction =
  | { type: "OPEN_LOCATION_SEARCH" }
  | { type: "CLOSE_LOCATION_SEARCH" }
  | { type: "OPEN_LOCATION"; tab?: LocationCardTab; detent?: MobileSheetDetent }
  | { type: "SET_LOCATION_TAB"; tab: LocationCardTab }
  | { type: "OPEN_GLOBAL_NEWS"; detent?: MobileSheetDetent }
  | { type: "TOGGLE_GLOBAL_NEWS" }
  | { type: "OPEN_STORY_CLUSTER" }
  | { type: "CLOSE_STORY_CLUSTER" }
  | { type: "TOGGLE_SECONDARY_MENU" }
  | { type: "CLOSE_SECONDARY_MENU" }
  | { type: "TOGGLE_LAYERS" }
  | { type: "CLOSE_LAYERS" }
  | { type: "CLOSE_PRIMARY" }
  | { type: "OPEN_SECONDARY"; tool: Exclude<SecondaryTool, "NONE"> }
  | { type: "CLOSE_SECONDARY" }
  | { type: "SET_MOBILE_DETENT"; detent: MobileSheetDetent }
  | { type: "TOGGLE_MOBILE_DETENT" }
  | { type: "RESET_ALL" };

export function panelReducer(
  state: PanelMachineState,
  action: PanelAction
): PanelMachineState {
  switch (action.type) {
    case "OPEN_LOCATION_SEARCH":
      return {
        ...state,
        activePanel: "LOCATION_SEARCH",
        secondaryTool: "NONE",
      };

    case "CLOSE_LOCATION_SEARCH":
      if (state.activePanel !== "LOCATION_SEARCH") return state;
      return {
        ...state,
        activePanel: "NONE",
      };

    case "OPEN_LOCATION":
      return {
        ...state,
        activePanel: "LOCATION",
        secondaryTool: "NONE",
        locationTab: action.tab ?? state.locationTab,
        mobileSheetDetent: action.detent ?? "collapsed",
      };

    case "SET_LOCATION_TAB":
      return {
        ...state,
        locationTab: action.tab,
      };

    case "OPEN_GLOBAL_NEWS":
      return {
        ...state,
        activePanel: "GLOBAL_NEWS",
        secondaryTool: "NONE",
        mobileSheetDetent: action.detent ?? "expanded",
      };

    case "TOGGLE_GLOBAL_NEWS":
      if (state.activePanel === "GLOBAL_NEWS") {
        return {
          ...state,
          activePanel: "NONE",
        };
      }
      return {
        ...state,
        activePanel: "GLOBAL_NEWS",
        secondaryTool: "NONE",
        mobileSheetDetent: "expanded",
      };

    case "OPEN_STORY_CLUSTER":
      return {
        ...state,
        activePanel: "STORY_CLUSTER",
        secondaryTool: "NONE",
        mobileSheetDetent: "collapsed",
      };

    case "CLOSE_STORY_CLUSTER":
      if (state.activePanel !== "STORY_CLUSTER") return state;
      return {
        ...state,
        activePanel: "NONE",
      };

    case "TOGGLE_SECONDARY_MENU":
      if (state.activePanel === "SECONDARY_MENU") {
        return {
          ...state,
          activePanel: "NONE",
        };
      }
      return {
        ...state,
        activePanel: "SECONDARY_MENU",
        secondaryTool: "NONE",
      };

    case "CLOSE_SECONDARY_MENU":
      if (state.activePanel !== "SECONDARY_MENU") return state;
      return {
        ...state,
        activePanel: "NONE",
      };

    case "TOGGLE_LAYERS":
      return {
        ...state,
        activePanel: state.activePanel === "LAYERS" ? "NONE" : "LAYERS",
      };

    case "CLOSE_LAYERS":
      if (state.activePanel !== "LAYERS") return state;
      return {
        ...state,
        activePanel: "NONE",
      };

    case "CLOSE_PRIMARY":
      if (state.activePanel === "NONE") return state;
      return {
        ...state,
        activePanel: "NONE",
        mobileSheetDetent: "collapsed",
      };

    case "OPEN_SECONDARY":
      return {
        ...state,
        activePanel:
          action.tool === "ARCHIVE" || action.tool === "GEO_CATEGORIES"
            ? "GLOBAL_NEWS"
            : "NONE",
        secondaryTool: action.tool,
        mobileSheetDetent: "expanded",
      };

    case "CLOSE_SECONDARY":
      return {
        ...state,
        secondaryTool: "NONE",
      };

    case "SET_MOBILE_DETENT":
      return {
        ...state,
        mobileSheetDetent: action.detent,
      };

    case "TOGGLE_MOBILE_DETENT":
      return {
        ...state,
        mobileSheetDetent:
          state.mobileSheetDetent === "collapsed" ? "expanded" : "collapsed",
      };

    case "RESET_ALL":
      return {
        ...INITIAL_PANEL_STATE,
      };

    default:
      return state;
  }
}
