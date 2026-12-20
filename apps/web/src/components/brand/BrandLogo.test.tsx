import { describe, expect, it } from "vitest";
import { renderToStaticMarkup } from "react-dom/server";
import { BrandLogo } from "./BrandLogo";

describe("BrandLogo", () => {
  it("renders a reusable mark with isolated gradient ids", () => {
    const first = renderToStaticMarkup(<BrandLogo idSuffix="header" />);
    const second = renderToStaticMarkup(<BrandLogo idSuffix="footer" showWordmark={false} />);

    expect(first).toContain('data-testid="brand-mark"');
    expect(first).toContain("ep-brand-horizon-header");
    expect(first).toContain("ep-brand-pulse-header");
    expect(first).toContain("EARTH");
    expect(first).toContain("PULSE");

    expect(second).toContain("ep-brand-horizon-footer");
    expect(second).toContain("ep-brand-pulse-footer");
    expect(second).not.toContain("EARTH");
  });

  it("uses an original geometric observation/pulse mark rather than a globe icon", () => {
    const html = renderToStaticMarkup(<BrandLogo idSuffix="test" />);

    expect(html).toContain("M5 33.5C5.4 26.7");
    expect(html).not.toContain("lucide");
    expect(html).not.toContain("<circle cx=\"12\" cy=\"12\"");
  });
});
