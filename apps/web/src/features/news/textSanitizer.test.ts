import { describe, it, expect } from "vitest";
import {
  decodeHtmlEntities,
  sanitizeNewsText,
  extractPublisherSummary,
  sanitizeUserFacingErrorMessage,
} from "./textSanitizer";

describe("News Text Sanitizer", () => {
  it("strips raw HTML tags and decodes named/numeric entities cleanly", () => {
    const raw =
      "<p>Global trade summit opens &amp; leaders pledge &#8377;50B clean&#x20;energy&rsquo;s shift.</p>";
    expect(sanitizeNewsText(raw)).toBe(
      "Global trade summit opens & leaders pledge ₹50B clean energy’s shift."
    );
  });

  it("removes WordPress/RSS boilerplate trailers and bracket ellipsis", () => {
    const raw =
      "Heavy monsoon rainfall disrupts transit in Mumbai [...] The post Heavy monsoon rainfall appeared first on Example News.";
    expect(sanitizeNewsText(raw)).toBe(
      "Heavy monsoon rainfall disrupts transit in Mumbai …"
    );
  });

  it("truncates excerpts cleanly on word boundaries without leaking entities", () => {
    const longText =
      "Scientists&nbsp;confirm new atmospheric observations across coastal&amp;mountain stations with multi-agency satellite corroboration spanning three continents for climate resilience planning.";
    const excerpt = extractPublisherSummary(longText, 95);
    expect(excerpt.length).toBeLessThanOrEqual(96);
    expect(excerpt.endsWith("…")).toBe(true);
    expect(excerpt).not.toContain("&nbsp;");
    expect(excerpt).not.toContain("&amp;");
  });

  it("handles double-encoded HTML safely", () => {
    expect(decodeHtmlEntities("A &amp;amp; B &amp;mdash; C")).toBe("A & B — C");
  });

  it("scrubs UUIDs, request IDs, stack traces, and low-level connection errors from user-facing messages", () => {
    expect(
      sanitizeUserFacingErrorMessage(
        "Request failed for 550e8400-e29b-41d4-a716-446655440000 at Object.fetch (/app/route.ts:12:5)"
      )
    ).toBe("Live data temporarily unavailable");
    expect(
      sanitizeUserFacingErrorMessage("ECONNREFUSED http://localhost:8080/api/v1/weather/context requestId=req_99abc")
    ).toBe("Live data temporarily unavailable");
    expect(
      sanitizeUserFacingErrorMessage("HTTP 503 upstream timeout jdbc:postgresql://db:5432/earthpulse")
    ).toBe("Live data temporarily unavailable");
    expect(
      sanitizeUserFacingErrorMessage("Collection delayed — showing last verified archive stories.")
    ).toBe("Collection delayed — showing last verified archive stories.");
    expect(sanitizeUserFacingErrorMessage(null)).toBe("Live data temporarily unavailable");
  });
});
