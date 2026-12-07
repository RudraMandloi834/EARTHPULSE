import { describe, it, expect } from "vitest";
import {
  formatSolarTimeLabel,
  getLocationLocalWallTime,
  getUtcOffsetMinutes,
  resolveDayPeriod,
  resolveTimeAndDayContext,
} from "./timeAndDayContext";

describe("Location-aware Time & Day Context", () => {
  it("resolves Delhi local time, IST offset, and afternoon day period from real solar times", () => {
    const nowMs = Date.UTC(2026, 11, 7, 9, 5, 0); // 2026-12-07T09:05Z -> 14:35 IST, Monday

    const ctx = resolveTimeAndDayContext({
      timezone: "Asia/Kolkata",
      timezoneAbbreviation: "IST",
      sunrise: "2026-12-07T06:58",
      sunset: "2026-12-07T17:24",
      isDay: 1,
      nowMs,
    });

    expect(ctx.timeZone).toBe("Asia/Kolkata");
    expect(ctx.timeZoneAbbreviation).toBe("IST");
    expect(ctx.utcOffsetMinutes).toBe(330);
    expect(ctx.localTimeLabel).toBe("2:35 PM");
    expect(ctx.localDateLabel).toBe("Monday, 7 December");
    expect(ctx.isDay).toBe(true);
    expect(ctx.dayPeriod).toBe("Afternoon");
    expect(ctx.dayNightStatus).toBe("day");
    expect(ctx.solarApproximate).toBe(false);
    expect(ctx.sunriseMs).not.toBeNull();
    expect(formatSolarTimeLabel(ctx.sunriseMs)).toBe("6:58 AM");
    expect(formatSolarTimeLabel(ctx.sunsetMs)).toBe("5:24 PM");
  });

  it("classifies pre-dawn, evening, and night periods from actual Delhi sunrise/sunset transitions", () => {
    const dayContext = (nowMs: number) =>
      resolveTimeAndDayContext({
        timezone: "Asia/Kolkata",
        sunrise: "2026-12-07T06:58",
        sunset: "2026-12-07T17:24",
        isDay: 1,
        nowMs,
      });

    // 17:40 local -> just after sunset -> Evening, night
    const evening = dayContext(Date.UTC(2026, 11, 7, 12, 10, 0));
    expect(evening.localTimeLabel).toBe("5:40 PM");
    expect(evening.dayPeriod).toBe("Evening");
    expect(evening.isDay).toBe(false);
    expect(evening.dayNightStatus).toBe("night");

    // 01:00 local next day -> pre-dawn -> Dawn, night
    const preDawn = dayContext(Date.UTC(2026, 11, 7, 19, 30, 0));
    expect(preDawn.localTimeLabel).toBe("1:00 AM");
    expect(preDawn.localDateLabel).toBe("Tuesday, 8 December");
    expect(preDawn.dayPeriod).toBe("Dawn");
    expect(preDawn.isDay).toBe(false);
    expect(preDawn.dayNightStatus).toBe("night");
  });

  it("resolves a second timezone (America/New_York) with its own local time and solar period", () => {
    const ctx = resolveTimeAndDayContext({
      timezone: "America/New_York",
      timezoneAbbreviation: "EST",
      sunrise: "2026-12-07T07:12",
      sunset: "2026-12-07T16:40",
      isDay: 0,
      nowMs: Date.UTC(2026, 11, 7, 9, 5, 0),
    });

    expect(ctx.timeZone).toBe("America/New_York");
    expect(ctx.timeZoneAbbreviation).toBe("EST");
    expect(ctx.utcOffsetMinutes).toBe(-300);
    expect(ctx.localTimeLabel).toBe("4:05 AM");
    expect(ctx.localDateLabel).toBe("Monday, 7 December");
    expect(ctx.isDay).toBe(false);
    expect(ctx.dayPeriod).toBe("Dawn");
    expect(ctx.dayNightStatus).toBe("night");
  });

  it("respects daylight saving time offset changes for the selected location", () => {
    const winter = resolveTimeAndDayContext({
      timezone: "America/New_York",
      timezoneAbbreviation: "EST",
      sunrise: "2026-12-07T07:12",
      sunset: "2026-12-07T16:40",
      isDay: 0,
      nowMs: Date.UTC(2026, 11, 7, 9, 5, 0),
    });
    const summer = resolveTimeAndDayContext({
      timezone: "America/New_York",
      timezoneAbbreviation: "EDT",
      sunrise: "2026-07-15T05:52",
      sunset: "2026-07-15T20:37",
      isDay: 1,
      nowMs: Date.UTC(2026, 6, 15, 12, 0, 0),
    });

    expect(winter.utcOffsetMinutes).toBe(-300);
    expect(winter.timeZoneAbbreviation).toBe("EST");
    expect(summer.utcOffsetMinutes).toBe(-240);
    expect(summer.timeZoneAbbreviation).toBe("EDT");
    expect(summer.localTimeLabel).toBe("8:00 AM");
    expect(summer.isDay).toBe(true);
  });

  it("classifies the noon boundary from actual solar times", () => {
    const noon = resolveTimeAndDayContext({
      timezone: "Asia/Kolkata",
      sunrise: "2026-12-07T06:58",
      sunset: "2026-12-07T17:24",
      isDay: 1,
      nowMs: Date.UTC(2026, 11, 7, 5, 30, 0), // 11:00 local -> Noon
    });
    expect(noon.dayPeriod).toBe("Noon");
    expect(noon.isDay).toBe(true);

    const lateMorning = resolveTimeAndDayContext({
      timezone: "Asia/Kolkata",
      sunrise: "2026-12-07T06:58",
      sunset: "2026-12-07T17:24",
      isDay: 1,
      nowMs: Date.UTC(2026, 11, 7, 4, 0, 0), // 09:30 local -> Morning
    });
    expect(lateMorning.dayPeriod).toBe("Morning");
  });

  it("falls back to an approximate day/night status when solar data is missing", () => {
    const day = resolveTimeAndDayContext({
      timezone: "Asia/Kolkata",
      timezoneAbbreviation: "IST",
      isDay: 1,
      nowMs: Date.UTC(2026, 11, 7, 9, 5, 0),
    });
    expect(day.solarApproximate).toBe(true);
    expect(day.dayPeriod).toBeNull();
    expect(day.isDay).toBe(true);
    expect(day.dayNightStatus).toBe("day");

    const night = resolveTimeAndDayContext({
      timezone: "Asia/Kolkata",
      isDay: 0,
      nowMs: Date.UTC(2026, 11, 7, 19, 30, 0),
    });
    expect(night.solarApproximate).toBe(true);
    expect(night.dayPeriod).toBeNull();
    expect(night.isDay).toBe(false);
    expect(night.dayNightStatus).toBe("night");
  });

  it("degrades gracefully when the timezone is missing instead of using browser local time", () => {
    const ctx = resolveTimeAndDayContext({
      timezone: null,
      timezoneAbbreviation: null,
      isDay: 1,
      nowMs: Date.UTC(2026, 11, 7, 9, 5, 0),
    });

    expect(ctx.timeZone).toBeNull();
    expect(ctx.utcOffsetMinutes).toBeNull();
    expect(ctx.localTimeLabel).toBe("9:05 AM");
    expect(ctx.localDateLabel).toBe("Monday, 7 December");
  });

  it("always resolves the selected location timezone, never the browser timezone", () => {
    const mumbai = resolveTimeAndDayContext({
      timezone: "Asia/Kolkata",
      timezoneAbbreviation: "IST",
      isDay: 1,
      nowMs: Date.UTC(2026, 11, 7, 9, 5, 0),
    });
    const london = resolveTimeAndDayContext({
      timezone: "Europe/London",
      timezoneAbbreviation: "GMT",
      isDay: 0,
      nowMs: Date.UTC(2026, 11, 7, 9, 5, 0),
    });

    // Same instant, different selected locations -> location-specific local times.
    expect(mumbai.localTimeLabel).toBe("2:35 PM");
    expect(mumbai.utcOffsetMinutes).toBe(330);
    expect(london.localTimeLabel).toBe("9:05 AM");
    // Europe/London is on GMT (UTC+00:00) in December.
    expect(london.utcOffsetMinutes).toBe(0);
    expect(mumbai.localTimeLabel).not.toBe(london.localTimeLabel);
  });

  it("resolves Mumbai local time and solar period on December 7", () => {
    const ctx = resolveTimeAndDayContext({
      timezone: "Asia/Kolkata",
      timezoneAbbreviation: "IST",
      sunrise: "2026-12-07T06:22",
      sunset: "2026-12-07T17:45",
      isDay: 1,
      nowMs: Date.UTC(2026, 11, 7, 9, 5, 0), // 14:35 IST, Monday
    });

    expect(ctx.timeZone).toBe("Asia/Kolkata");
    expect(ctx.timeZoneAbbreviation).toBe("IST");
    expect(ctx.utcOffsetMinutes).toBe(330);
    expect(ctx.localTimeLabel).toBe("2:35 PM");
    expect(ctx.localDateLabel).toBe("Monday, 7 December");
    expect(ctx.isDay).toBe(true);
    expect(ctx.dayPeriod).toBe("Afternoon");
    expect(ctx.solarApproximate).toBe(false);
  });

  it("keeps New York and India calendars on different dates at the same instant", () => {
    const ny = resolveTimeAndDayContext({
      timezone: "America/New_York",
      timezoneAbbreviation: "EST",
      sunrise: "2026-12-06T09:30",
      sunset: "2026-12-06T14:10",
      isDay: 0,
      nowMs: Date.UTC(2026, 11, 6, 20, 30, 0), // NY: Dec 6 15:30 EST; India: Dec 7 02:00 IST
    });
    const mumbai = resolveTimeAndDayContext({
      timezone: "Asia/Kolkata",
      timezoneAbbreviation: "IST",
      sunrise: "2026-12-07T06:22",
      sunset: "2026-12-07T17:45",
      isDay: 1,
      nowMs: Date.UTC(2026, 11, 6, 20, 30, 0),
    });

    expect(ny.localDateLabel).toBe("Sunday, 6 December");
    expect(ny.localTimeLabel).toBe("3:30 PM");
    expect(ny.isDay).toBe(false);
    expect(mumbai.localDateLabel).toBe("Monday, 7 December");
    expect(mumbai.localTimeLabel).toBe("2:00 AM");
    expect(mumbai.isDay).toBe(false);
  });

  it("rolls the Tokyo local date across midnight without losing the new day", () => {
    const beforeMidnight = resolveTimeAndDayContext({
      timezone: "Asia/Tokyo",
      timezoneAbbreviation: "JST",
      sunrise: "2026-12-30T05:50",
      sunset: "2026-12-30T17:10",
      isDay: 1,
      nowMs: Date.UTC(2026, 11, 30, 14, 59, 0), // Tokyo: Dec 30 2026 23:59
    });
    const afterMidnight = resolveTimeAndDayContext({
      timezone: "Asia/Tokyo",
      timezoneAbbreviation: "JST",
      sunrise: "2026-12-31T05:50",
      sunset: "2026-12-31T17:10",
      isDay: 1,
      nowMs: Date.UTC(2026, 11, 30, 15, 0, 0), // Tokyo: Dec 31 2026 00:00
    });

    expect(beforeMidnight.localDateLabel).toBe("Wednesday, 30 December");
    expect(afterMidnight.localDateLabel).toBe("Thursday, 31 December");
    expect(afterMidnight.localTimeLabel).toBe("12:00 AM");
  });

  it("rolls the selected location local date at local midnight (23:59 -> 00:00)", () => {
    const beforeMidnight = resolveTimeAndDayContext({
      timezone: "Asia/Kolkata",
      timezoneAbbreviation: "IST",
      sunrise: "2026-12-06T06:22",
      sunset: "2026-12-06T17:45",
      isDay: 0,
      nowMs: Date.UTC(2026, 11, 6, 18, 29, 0), // Mumbai: Dec 6 23:59 IST
    });
    const afterMidnight = resolveTimeAndDayContext({
      timezone: "Asia/Kolkata",
      timezoneAbbreviation: "IST",
      sunrise: "2026-12-07T06:22",
      sunset: "2026-12-07T17:45",
      isDay: 1,
      nowMs: Date.UTC(2026, 11, 6, 18, 30, 0), // Mumbai: Dec 7 00:00 IST
    });

    expect(beforeMidnight.localDateLabel).toBe("Sunday, 6 December");
    expect(beforeMidnight.localTimeLabel).toBe("11:59 PM");
    expect(afterMidnight.localDateLabel).toBe("Monday, 7 December");
    expect(afterMidnight.localTimeLabel).toBe("12:00 AM");
  });

  it("exposes raw wall-clock parts and UTC offset helpers", () => {
    const wall = getLocationLocalWallTime("Asia/Kolkata", Date.UTC(2026, 11, 7, 9, 5, 0));
    expect(wall).not.toBeNull();
    expect(wall?.hours).toBe(14);
    expect(wall?.minutes).toBe(35);
    expect(wall?.minutesOfDay).toBe(875);
    expect(wall?.hour12Label).toBe("2:35 PM");
    expect(wall?.dateLabel).toBe("Monday, 7 December");
    expect(getUtcOffsetMinutes("Asia/Kolkata", Date.UTC(2026, 11, 7, 9, 5, 0))).toBe(330);
    expect(resolveDayPeriod(875, Date.UTC(2026, 11, 7, 6, 58), Date.UTC(2026, 11, 7, 17, 24))).toBe(
      "Afternoon"
    );
    expect(resolveDayPeriod(1200, Date.UTC(2026, 11, 7, 6, 58), Date.UTC(2026, 11, 7, 17, 24))).toBe("Night");
  });
});
