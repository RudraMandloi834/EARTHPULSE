"use client";

import Image from "next/image";
import { cn } from "@/lib/utils";
import { pickCricketImage, pickCricketWideImage } from "@/features/sports/cricketImages";

/**
 * Subtle, deterministic cricket photography backdrop.
 *
 * The parent gradient remains the fallback surface: if the image fails to
 * load it hides itself and the gradient still renders. Images never block
 * match data — they are decorative, lazy by default, and sized with
 * `sizes` so phones never download the desktop variant.
 */
export function CricketImageBackground({
  seed,
  large = false,
  wide = false,
  eager = false,
  priority = false,
  sizes,
  quality = 78,
  className,
  testId,
}: {
  seed: string;
  large?: boolean;
  /** Prefer the cinematic 16:9-ish subset used by hero surfaces. */
  wide?: boolean;
  eager?: boolean;
  /** LCP hero image: eager loading plus high fetch priority. */
  priority?: boolean;
  sizes?: string;
  quality?: number;
  className?: string;
  testId?: string;
}) {
  const choice = wide ? pickCricketWideImage(seed) : pickCricketImage(seed);

  return (
    <Image
      src={large ? choice.src1920 : choice.src960}
      sizes={
        sizes ??
        (large
          ? "(min-width: 1280px) 1600px, 100vw"
          : "(max-width: 767px) 92vw, (max-width: 1279px) 46vw, 31vw")
      }
      alt=""
      aria-hidden="true"
      fill
      priority={priority}
      loading={priority ? undefined : eager ? "eager" : "lazy"}
      quality={quality}
      data-testid={testId}
      onError={(event) => {
        event.currentTarget.style.opacity = "0";
      }}
      className={cn("pointer-events-none object-cover", className)}
    />
  );
}
