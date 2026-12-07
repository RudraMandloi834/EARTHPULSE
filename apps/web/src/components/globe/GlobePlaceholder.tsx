import React from "react";
import { Compass, Sparkles } from "lucide-react";
import { Badge } from "@/components/ui/Badge";

export function GlobePlaceholder() {
  return (
    <div className="ep-gradient-border relative flex aspect-[16/10] w-full max-w-4xl flex-col items-center justify-center overflow-hidden rounded-2xl border border-[#26344A] bg-gradient-to-b from-[#080D18] to-[#050711] p-8 text-center shadow-2xl">
      {/* Subtle atmospheric ambient glow */}
      <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
        <div className="h-72 w-72 rounded-full bg-[#38BDF8]/10 blur-3xl" />
        <div className="h-96 w-96 rounded-full border border-[#8B5CF6]/20 animate-spin duration-[40000ms]" />
        <div className="h-64 w-64 rounded-full border border-[#26344A]" />
      </div>

      <div className="relative z-10 flex flex-col items-center max-w-md">
        <div className="ep-gradient-border mb-4 flex h-14 w-14 items-center justify-center rounded-2xl bg-[#121B2C] text-[#38BDF8] shadow-glow-violet">
          <Compass className="h-7 w-7" />
        </div>

        <Badge variant="violet" className="mb-3">
          <Sparkles className="h-3 w-3" />
          Cinematic 3D Viewport Ready
        </Badge>

        <h3 className="text-xl font-semibold text-[#F4F7FF]">
          Globe Foundation Prepared
        </h3>
        <p className="mt-2 text-sm text-[#A5B2C8] leading-relaxed">
          The globe canvas viewport is primed for Phase 1 (Cinematic Earth &amp; CesiumJS / WebGL integration).
          Neon Orbit shaders and geospatial data pipelines will mount here.
        </p>

        <div className="mt-6 flex flex-wrap items-center justify-center gap-3 text-xs text-[#A5B2C8]">
          <span className="rounded-md border border-[#26344A] bg-[#0D1422] px-2.5 py-1">
            Projection: WGS84
          </span>
          <span className="rounded-md border border-[#26344A] bg-[#0D1422] px-2.5 py-1">
            Theme: Neon Orbit
          </span>
          <span className="rounded-md border border-[#26344A] bg-[#0D1422] px-2.5 py-1">
            Target: Phase 1
          </span>
        </div>
      </div>
    </div>
  );
}
