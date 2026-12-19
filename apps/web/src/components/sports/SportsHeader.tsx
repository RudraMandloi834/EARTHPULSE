import Link from "next/link";
import { ArrowUpRight } from "lucide-react";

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
        <div className="flex min-w-0 items-center gap-3">
          <Link
            href="/"
            aria-label="Earthpulse home"
            className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full border border-[#38BDF8]/30 bg-[#0A1725] text-[#7DD3FC] transition-colors hover:border-[#38BDF8]/70 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
          >
            <svg
              viewBox="0 0 24 24"
              className="h-4 w-4"
              fill="none"
              stroke="currentColor"
              strokeWidth="1.6"
              aria-hidden="true"
            >
              <circle cx="12" cy="12" r="8.5" />
              <path d="M5.6 7.2c3.1 1 5.4 3.4 6.4 6.6" />
              <path d="M18.4 16.8c-3.1-1-5.4-3.4-6.4-6.6" />
            </svg>
          </Link>
          <div className="min-w-0">
            <p className="truncate text-[9px] font-semibold uppercase tracking-[0.28em] text-[#7C8CA8]">
              Earthpulse Cricket
            </p>
            <p className="truncate text-[13px] font-semibold tracking-tight text-[#F4F7FF]">
              Cricket Intelligence
            </p>
          </div>
        </div>

        <Link
          href="/platform"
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
