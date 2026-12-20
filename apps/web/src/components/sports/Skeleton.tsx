import { cn } from "@/lib/utils";

/**
 * Skeleton primitives for the Cricket Centre. Skeletons are decorative and
 * hidden from assistive technology while real backend data loads.
 */

export function Skeleton({ className }: { className?: string }) {
  return (
    <div
      aria-hidden="true"
      className={cn("animate-pulse rounded-md bg-white/[0.07]", className)}
    />
  );
}

export function MatchCardSkeleton() {
  return (
    <div className="overflow-hidden rounded-[22px] border border-white/[0.07] bg-[#0A101B]">
      <Skeleton className="h-[132px] w-full rounded-none" />
      <div className="px-4 pb-4 pt-3 sm:px-5">
        <div className="space-y-3">
          <div className="flex items-center gap-3">
            <Skeleton className="h-10 w-10 rounded-full" />
            <Skeleton className="h-4 w-1/2" />
            <Skeleton className="ml-auto h-5 w-12" />
          </div>
          <div className="flex items-center gap-3">
            <Skeleton className="h-10 w-10 rounded-full" />
            <Skeleton className="h-4 w-1/2" />
            <Skeleton className="ml-auto h-5 w-12" />
          </div>
        </div>
        <div className="mt-4 flex items-center justify-between gap-3">
          <Skeleton className="h-3 w-2/3" />
          <Skeleton className="h-8 w-24 rounded-full" />
        </div>
      </div>
    </div>
  );
}

export function MatchGridSkeleton({ count = 6 }: { count?: number }) {
  return (
    <div
      data-testid="cricket-loading-skeleton"
      className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3"
      role="status"
      aria-label="Loading cricket matches"
    >
      {Array.from({ length: count }, (_, index) => (
        <MatchCardSkeleton key={index} />
      ))}
    </div>
  );
}

export function HeroSkeleton() {
  return (
    <div
      data-testid="cricket-hero-skeleton"
      className="overflow-hidden rounded-[26px] border border-white/[0.07] bg-[#0A101B]"
    >
      <div className="relative h-[284px] overflow-hidden p-5 sm:p-6">
        <Skeleton className="h-3 w-32" />
        <Skeleton className="mt-4 h-10 w-3/4 max-w-xl" />
        <Skeleton className="mt-3 h-4 w-1/2 max-w-md" />
        <div className="mt-8 max-w-md rounded-2xl border border-white/[0.07] p-4">
          <Skeleton className="h-3 w-24" />
          <Skeleton className="mt-3 h-8 w-2/3" />
          <Skeleton className="mt-3 h-4 w-1/2" />
        </div>
      </div>
    </div>
  );
}

export function MatchDetailSkeleton() {
  return (
    <div
      data-testid="match-detail-skeleton"
      className="space-y-5"
      role="status"
      aria-label="Loading match details"
    >
      <div className="overflow-hidden rounded-[26px] border border-white/[0.07] bg-[#0A101B] p-6 sm:p-10">
        <Skeleton className="h-3 w-28" />
        <Skeleton className="mt-4 h-10 w-2/3" />
        <Skeleton className="mt-3 h-14 w-1/2" />
      </div>
      <Skeleton className="h-12 w-full rounded-xl" />
      <Skeleton className="h-48 w-full rounded-[22px]" />
      <Skeleton className="h-64 w-full rounded-[22px]" />
    </div>
  );
}

export function SportsPulseSkeleton() {
  return (
    <div
      data-testid="sports-pulse-skeleton"
      className="rounded-xl border border-[#26344A] bg-[#0D1422]/70 p-3"
      role="status"
      aria-label="Loading Sports Pulse"
    >
      <Skeleton className="h-3 w-24" />
      <Skeleton className="mt-2 h-4 w-3/4" />
      <Skeleton className="mt-2 h-3 w-1/2" />
    </div>
  );
}
