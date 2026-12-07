import type { StoryAccentTone } from "@/features/news/storyClusters";

const storyGlowSpriteCache = new Map<string, string>();

export interface BreathingTransform {
  scale: number;
  alpha: number;
}

export interface BreathingTransformOptions {
  intensityTier?: 1 | 2 | 3;
  hasActiveSelection?: boolean;
  isNearbyToSelection?: boolean;
}

/**
 * Computes organic, calm breathing animation transforms for Story Glow billboards:
 * - Importance hierarchy separates ordinary, developing, and major events cleanly
 * - Distinct asynchronous per-cluster phase & slow ~5.5s period avoid mechanical strobing
 * - Honors `prefers-reduced-motion` by returning static luminous scale and opacity
 */
export function getBreathingTransform(
  elapsedSec: number,
  phaseIndex: number,
  reducedMotion: boolean,
  isSelected: boolean,
  isHovered: boolean,
  options: BreathingTransformOptions = {}
): BreathingTransform {
  const tier = options.intensityTier ?? 2;
  const hasSelection = Boolean(options.hasActiveSelection);
  const isNearby = Boolean(options.isNearbyToSelection);

  const focusAlphaFactor =
    !hasSelection || isSelected || isHovered
      ? 1.0
      : isNearby
        ? 0.82
        : 0.62;

  const tierScaleBase = isSelected
    ? 1.24
    : isHovered
      ? 1.14
      : tier === 3
        ? 1.16
        : tier === 2
          ? 1.02
          : 0.90;

  const tierAlphaBase =
    tier === 3 ? 0.90 : tier === 2 ? 0.82 : 0.72;

  if (reducedMotion) {
    return {
      scale: tierScaleBase,
      alpha: isSelected
        ? 1.0
        : Math.min(1.0, (isHovered ? 0.96 : tierAlphaBase) * focusAlphaFactor),
    };
  }

  // Slow organic breathing cycle (~5.5s base period) with prime phase dispersion per cluster
  const phase = phaseIndex * 1.13;
  const primaryWave = Math.sin(elapsedSec * 1.15 + phase);
  const harmonicWave = Math.sin(elapsedSec * 0.68 + phase * 1.7);
  const combinedWave = primaryWave * 0.75 + harmonicWave * 0.25;

  const amplitude = isSelected ? 0.045 : isHovered ? 0.035 : tier === 3 ? 0.08 : tier === 2 ? 0.06 : 0.045;
  const rawAlpha = isSelected
    ? 1.0
    : isHovered
      ? 0.96
      : tierAlphaBase + ((combinedWave + 1) * 0.065);

  return {
    scale: tierScaleBase + combinedWave * amplitude,
    alpha: isSelected ? 1.0 : Math.min(1.0, rawAlpha * focusAlphaFactor),
  };
}

/**
 * Generates an atmospheric, multi-layered Neon Orbit glow sprite:
 * - Soft wide bloom falloff with zero harsh outlined circles
 * - Smooth cyan -> electric blue -> violet -> neon pink color gradients
 * - Delicate orbital pulse arcs around major/developing/focused hubs
 * - Preserves underlying satellite imagery via balanced semi-transparent halos
 */
export function getStoryGlowSprite(
  accentTone: StoryAccentTone,
  intensityTier: 1 | 2 | 3,
  isSelected: boolean,
  isHovered: boolean
): string {
  if (typeof document === "undefined") return "";

  const key = `v2:${accentTone}:t${intensityTier}:${isSelected ? "sel" : "norm"}:${
    isHovered ? "hov" : "idle"
  }`;
  const cached = storyGlowSpriteCache.get(key);
  if (cached) return cached;

  const size = isSelected ? 164 : intensityTier === 3 ? 148 : intensityTier === 2 ? 120 : 96;
  const canvas = document.createElement("canvas");
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext("2d");
  if (!ctx) return "";

  const cx = size / 2;
  const cy = size / 2;

  // Rich Neon Orbit gradient stops (avoiding harsh uniform cyan blobs)
  let auraStop0 = "rgba(56, 189, 248, 0.44)"; // Ice cyan
  let auraStop1 = "rgba(59, 130, 246, 0.24)"; // Electric blue
  let auraStop2 = "rgba(139, 92, 246, 0.09)"; // Soft violet fringe
  let midAuraRgba = "rgba(56, 189, 248, 0.20)";
  let coreColor = "#E0F2FE";
  let coreRimColor = "#38BDF8";
  let arcPrimary = "#38BDF8";
  let arcSecondary = "#8B5CF6";

  if (accentTone === "amber") {
    auraStop0 = "rgba(251, 191, 36, 0.48)";
    auraStop1 = "rgba(244, 114, 208, 0.28)"; // Magenta-pink transition
    auraStop2 = "rgba(139, 92, 246, 0.12)"; // Electric violet fringe
    midAuraRgba = "rgba(244, 114, 208, 0.22)";
    coreColor = "#FEF3C7";
    coreRimColor = "#FBBF24";
    arcPrimary = "#F472D0";
    arcSecondary = "#8B5CF6";
  } else if (accentTone === "violet" || isSelected) {
    auraStop0 = intensityTier === 3 || isSelected ? "rgba(139, 92, 246, 0.50)" : "rgba(139, 92, 246, 0.42)";
    auraStop1 = "rgba(59, 130, 246, 0.26)"; // Electric blue
    auraStop2 = "rgba(244, 114, 208, 0.12)"; // Pink atmospheric fringe
    midAuraRgba = "rgba(244, 114, 208, 0.16)";
    coreColor = "#F3E8FF";
    coreRimColor = "#8B5CF6";
    arcPrimary = "#8B5CF6";
    arcSecondary = "#F472D0";
  }

  // 1. Wide multi-stop atmospheric corona (smooth light falloff to 0 alpha)
  const outerR = size * 0.48;
  const outerGrad = ctx.createRadialGradient(cx, cy, size * 0.02, cx, cy, outerR);
  outerGrad.addColorStop(0, auraStop0);
  outerGrad.addColorStop(0.32, auraStop1);
  outerGrad.addColorStop(0.65, auraStop2);
  outerGrad.addColorStop(1, "rgba(5, 7, 17, 0)");
  ctx.fillStyle = outerGrad;
  ctx.beginPath();
  ctx.arc(cx, cy, outerR, 0, Math.PI * 2);
  ctx.fill();

  // 2. Soft harmonic mid-glow halo giving luminous depth without obscuring satellite terrain
  const midGrad = ctx.createRadialGradient(
    cx - size * 0.015,
    cy - size * 0.015,
    1,
    cx,
    cy,
    size * 0.27
  );
  midGrad.addColorStop(0, isSelected ? "rgba(244, 247, 255, 0.36)" : "rgba(244, 247, 255, 0.22)");
  midGrad.addColorStop(0.48, midAuraRgba);
  midGrad.addColorStop(1, "rgba(5, 7, 17, 0)");
  ctx.fillStyle = midGrad;
  ctx.beginPath();
  ctx.arc(cx, cy, size * 0.27, 0, Math.PI * 2);
  ctx.fill();

  // 3. Delicate outward orbital pulse filaments for Developing/Major/Hovered/Selected stories
  if (isSelected || isHovered || intensityTier >= 2) {
    const orbitR = isSelected ? size * 0.32 : intensityTier === 3 ? size * 0.27 : size * 0.23;
    ctx.lineCap = "round";

    ctx.strokeStyle = arcPrimary;
    ctx.globalAlpha = isSelected ? 0.85 : isHovered ? 0.65 : intensityTier === 3 ? 0.48 : 0.28;
    ctx.lineWidth = isSelected ? 1.7 : intensityTier === 3 ? 1.3 : 1.0;
    ctx.beginPath();
    ctx.arc(cx, cy, orbitR, -Math.PI * 0.38, Math.PI * 0.58);
    ctx.stroke();

    ctx.strokeStyle = arcSecondary;
    ctx.globalAlpha = isSelected ? 0.82 : isHovered ? 0.58 : intensityTier === 3 ? 0.44 : 0.24;
    ctx.beginPath();
    ctx.arc(cx, cy, orbitR, Math.PI * 0.82, Math.PI * 1.44);
    ctx.stroke();

    // Soft outer secondary wave ring exclusively for major events & active selection
    if (isSelected || intensityTier === 3) {
      const waveR = isSelected ? size * 0.41 : size * 0.36;
      ctx.strokeStyle = arcSecondary;
      ctx.globalAlpha = isSelected ? 0.38 : 0.22;
      ctx.lineWidth = 1.0;
      ctx.beginPath();
      ctx.arc(cx, cy, waveR, 0, Math.PI * 2);
      ctx.stroke();
    }

    ctx.globalAlpha = 1.0;
  }

  // 4. Luminous radiant central star core
  const coreRadius = isSelected ? 10.2 : intensityTier === 3 ? 9.0 : intensityTier === 2 ? 7.4 : 6.0;
  const coreGrad = ctx.createRadialGradient(cx, cy, 0.5, cx, cy, coreRadius * 1.45);
  coreGrad.addColorStop(0, "#FFFFFF");
  coreGrad.addColorStop(0.32, coreColor);
  coreGrad.addColorStop(0.68, coreRimColor);
  coreGrad.addColorStop(1, "rgba(56, 189, 248, 0)");
  ctx.fillStyle = coreGrad;
  ctx.beginPath();
  ctx.arc(cx, cy, coreRadius * 1.45, 0, Math.PI * 2);
  ctx.fill();

  const url = canvas.toDataURL();
  storyGlowSpriteCache.set(key, url);
  return url;
}
