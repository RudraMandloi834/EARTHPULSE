import { describe, it, expect } from "vitest";
import {
  INITIAL_PANEL_STATE,
  panelReducer,
} from "./panelState";

describe("Globe-First Panel State Machine", () => {
  it("starts with NONE active panel and collapsed mobile detent", () => {
    expect(INITIAL_PANEL_STATE).toEqual({
      activePanel: "NONE",
      secondaryTool: "NONE",
      mobileSheetDetent: "collapsed",
      locationTab: "weather",
    });
  });

  it("enforces mutual exclusion between LOCATION, GLOBAL_NEWS, and LAYERS", () => {
    let state = panelReducer(INITIAL_PANEL_STATE, { type: "TOGGLE_LAYERS" });
    expect(state.activePanel).toBe("LAYERS");

    // Selecting a location auto-closes LAYERS
    state = panelReducer(state, { type: "OPEN_LOCATION" });
    expect(state.activePanel).toBe("LOCATION");
    expect(state.mobileSheetDetent).toBe("collapsed");

    // Opening Global News auto-closes LOCATION
    state = panelReducer(state, { type: "OPEN_GLOBAL_NEWS" });
    expect(state.activePanel).toBe("GLOBAL_NEWS");
    expect(state.mobileSheetDetent).toBe("expanded");

    // Opening LAYERS auto-closes GLOBAL_NEWS popover overlap
    state = panelReducer(state, { type: "TOGGLE_LAYERS" });
    expect(state.activePanel).toBe("LAYERS");
  });

  it("toggles Global News open and closed cleanly", () => {
    const opened = panelReducer(INITIAL_PANEL_STATE, { type: "TOGGLE_GLOBAL_NEWS" });
    expect(opened.activePanel).toBe("GLOBAL_NEWS");

    const closed = panelReducer(opened, { type: "TOGGLE_GLOBAL_NEWS" });
    expect(closed.activePanel).toBe("NONE");
  });

  it("switches Location Weather | News tabs cleanly", () => {
    let state = panelReducer(INITIAL_PANEL_STATE, { type: "OPEN_LOCATION" });
    expect(state.locationTab).toBe("weather");

    state = panelReducer(state, { type: "SET_LOCATION_TAB", tab: "news" });
    expect(state.locationTab).toBe("news");

    state = panelReducer(state, { type: "TOGGLE_MOBILE_DETENT" });
    expect(state.mobileSheetDetent).toBe("expanded");

    state = panelReducer(state, { type: "CLOSE_PRIMARY" });
    expect(state.activePanel).toBe("NONE");
    expect(state.mobileSheetDetent).toBe("collapsed");
  });

  it("routes secondary Archive and Geo Categories into Global News cleanly and resets on RESET_ALL", () => {
    let state = panelReducer(INITIAL_PANEL_STATE, {
      type: "OPEN_SECONDARY",
      tool: "ARCHIVE",
    });
    expect(state.activePanel).toBe("GLOBAL_NEWS");
    expect(state.secondaryTool).toBe("ARCHIVE");

    state = panelReducer(state, { type: "OPEN_SECONDARY", tool: "EVENT_INTEL" });
    expect(state.activePanel).toBe("NONE");
    expect(state.secondaryTool).toBe("EVENT_INTEL");

    state = panelReducer(state, { type: "RESET_ALL" });
    expect(state).toEqual(INITIAL_PANEL_STATE);
  });

  it("enforces mutual exclusivity for LOCATION_SEARCH and SECONDARY_MENU overlays", () => {
    let state = panelReducer(INITIAL_PANEL_STATE, { type: "OPEN_LOCATION_SEARCH" });
    expect(state.activePanel).toBe("LOCATION_SEARCH");

    // Selecting a location opens LOCATION and replaces LOCATION_SEARCH
    state = panelReducer(state, { type: "OPEN_LOCATION" });
    expect(state.activePanel).toBe("LOCATION");

    // Opening Global News closes LOCATION automatically
    state = panelReducer(state, { type: "OPEN_GLOBAL_NEWS" });
    expect(state.activePanel).toBe("GLOBAL_NEWS");

    // Closing LOCATION_SEARCH while GLOBAL_NEWS is open does NOT clobber GLOBAL_NEWS
    state = panelReducer(state, { type: "CLOSE_LOCATION_SEARCH" });
    expect(state.activePanel).toBe("GLOBAL_NEWS");

    // Opening SECONDARY_MENU (mobile More sheet) closes GLOBAL_NEWS automatically
    state = panelReducer(state, { type: "TOGGLE_SECONDARY_MENU" });
    expect(state.activePanel).toBe("SECONDARY_MENU");

    // Opening search from More sheet closes SECONDARY_MENU automatically
    state = panelReducer(state, { type: "OPEN_LOCATION_SEARCH" });
    expect(state.activePanel).toBe("LOCATION_SEARCH");

    // Closing active search returns cleanly to NONE
    state = panelReducer(state, { type: "CLOSE_LOCATION_SEARCH" });
    expect(state.activePanel).toBe("NONE");

    // Toggling SECONDARY_MENU on and off cleanly returns to NONE
    state = panelReducer(state, { type: "TOGGLE_SECONDARY_MENU" });
    expect(state.activePanel).toBe("SECONDARY_MENU");
    state = panelReducer(state, { type: "CLOSE_SECONDARY_MENU" });
    expect(state.activePanel).toBe("NONE");

    // Story Cluster card integrates strictly into mutual exclusivity
    state = panelReducer(state, { type: "OPEN_STORY_CLUSTER" });
    expect(state.activePanel).toBe("STORY_CLUSTER");
    state = panelReducer(state, { type: "OPEN_LOCATION" });
    expect(state.activePanel).toBe("LOCATION");
    state = panelReducer(state, { type: "CLOSE_STORY_CLUSTER" }); // ignored while LOCATION active
    expect(state.activePanel).toBe("LOCATION");
    state = panelReducer(state, { type: "OPEN_STORY_CLUSTER" });
    expect(state.activePanel).toBe("STORY_CLUSTER");
    state = panelReducer(state, { type: "CLOSE_STORY_CLUSTER" });
    expect(state.activePanel).toBe("NONE");
  });
});
