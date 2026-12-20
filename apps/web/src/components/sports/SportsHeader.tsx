import Link from "next/link";
import { ArrowUpRight } from "lucide-react";
import { BrandLogo } from "@/components/brand/BrandLogo";

/**
 * Compact sports shell header. Deliberately lightweight: no location search,
 * no globe controls and no client state, so the Cricket Centre can paint its
 * shell immediately without loading unrelated workspace code.
 */
export function SportsHeader() {
  return (
    <header
      data-testid="sports-header"
      className="ep-safe-top relative z-40 border-b border-white/[0.06] bg-[#050711]/80 backdrop-blur-xl"
    >
      <div className="mx-auto flex h-14 max-w-[1600px] items-center justify-between gap-3 px-4 sm:px-6 xl:px-8">
        <Link
          href="/"
          prefetch={false}
          aria-label="EARTHPULSE home"
          className="flex min-h-[44px] min-w-0 items-center rounded-xl px-0.5 transition-colors hover:bg-white/[0.03] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          <BrandLogo
            idSuffix="sports-header"
            markClassName="h-9 w-9"
            showTagline
            tagline="Cricket Intelligence"
            wordmarkClassName="hidden min-[370px]:inline-flex"
          />
        </Link>

        <Link
          href="/platform"
          prefetch={false}
          className="inline-flex min-h-[36px] shrink-0 items-center gap-1.5 rounded-full border border-white/10 bg-white/[0.035] px-3.5 text-xs font-medium text-[#C8D2E2] backdrop-blur transition-colors hover:border-[#38BDF8]/45 hover:text-[#F4F7FF] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          <span className="sm:hidden">Platform</span>
          <span className="hidden sm:inline">Live Platform</span>
          <ArrowUpRight className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
      </div>
    </header>
  );
}
