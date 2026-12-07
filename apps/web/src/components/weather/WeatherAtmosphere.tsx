"use client";

import React, { useEffect, useRef, useState } from "react";
import {
  resolveWeatherAtmosphere,
  WeatherAtmosphereInputCurrent,
  WeatherSceneKind,
} from "@/features/weather/weatherAtmosphere";

interface WeatherAtmosphereProps {
  current?: WeatherAtmosphereInputCurrent | null;
  isLoading?: boolean;
  error?: string | null;
  isActive: boolean;
}

interface SceneRenderKey {
  scene: WeatherSceneKind;
  isNight: boolean;
}

const RAIN_STREAKS = [
  { left: "11%", height: "38px", delay: "0s", duration: "1.15s", opacity: 0.34 },
  { left: "23%", height: "48px", delay: "0.4s", duration: "1.35s", opacity: 0.28 },
  { left: "34%", height: "34px", delay: "0.75s", duration: "1.1s", opacity: 0.36 },
  { left: "47%", height: "52px", delay: "0.2s", duration: "1.45s", opacity: 0.25 },
  { left: "58%", height: "40px", delay: "0.9s", duration: "1.2s", opacity: 0.32 },
  { left: "70%", height: "46px", delay: "0.55s", duration: "1.3s", opacity: 0.28 },
  { left: "82%", height: "36px", delay: "0.15s", duration: "1.18s", opacity: 0.35 },
  { left: "91%", height: "44px", delay: "0.68s", duration: "1.4s", opacity: 0.26 },
];

const SNOW_FLAKES = [
  { left: "14%", size: "3px", delay: "0s", duration: "6.8s" },
  { left: "29%", size: "4px", delay: "1.7s", duration: "7.5s" },
  { left: "46%", size: "2.5px", delay: "3.1s", duration: "6.2s" },
  { left: "63%", size: "3.5px", delay: "0.8s", duration: "7.9s" },
  { left: "78%", size: "3px", delay: "2.4s", duration: "6.6s" },
  { left: "89%", size: "4px", delay: "4.2s", duration: "7.3s" },
];

function SceneBackdrop({
  scene,
  isNight,
}: {
  scene: WeatherSceneKind;
  isNight: boolean;
}) {
  if (scene === "sunny" && !isNight) {
    return (
      <>
        {/* Deep sky-blue atmosphere */}
        <div
          className="absolute inset-0"
          style={{
            background:
              "linear-gradient(155deg, #0E2F54 0%, #15436B 44%, #1A3A5A 72%, #0D1422 100%)",
          }}
        />
        {/* Soft realistic sun halo positioned calmly off to upper-right */}
        <div
          className="absolute -right-12 -top-12 h-64 w-64 rounded-full blur-2xl"
          style={{
            background:
              "radial-gradient(circle, rgba(255, 240, 214, 0.52) 0%, rgba(251, 211, 141, 0.24) 36%, rgba(117, 216, 232, 0.08) 65%, transparent 78%)",
          }}
        />
        {/* Warm diffused edge bounce light */}
        <div
          className="absolute -left-16 bottom-8 h-56 w-56 rounded-full blur-3xl opacity-55"
          style={{
            background:
              "radial-gradient(circle, rgba(254, 215, 170, 0.24) 0%, rgba(117, 216, 232, 0.08) 55%, transparent 75%)",
          }}
        />
        {/* Delicate wispy cirrus cloud veil */}
        <div
          className="ep-atmo-cloud absolute inset-x-0 bottom-0 h-44 opacity-50"
          style={{
            background:
              "radial-gradient(ellipse 80% 55% at 30% 95%, rgba(226, 238, 249, 0.22), transparent 70%), radial-gradient(ellipse 65% 45% at 78% 85%, rgba(166, 233, 244, 0.14), transparent 72%)",
          }}
        />
      </>
    );
  }

  if (scene === "sunny" && isNight) {
    return (
      <>
        <div
          className="absolute inset-0"
          style={{
            background:
              "linear-gradient(160deg, #060D1D 0%, #0D1F3C 52%, #0D1422 100%)",
          }}
        />
        <div
          className="absolute -right-8 -top-8 h-48 w-48 rounded-full blur-2xl opacity-75"
          style={{
            background:
              "radial-gradient(circle, rgba(166, 233, 244, 0.28) 0%, rgba(117, 216, 232, 0.10) 48%, transparent 75%)",
          }}
        />
      </>
    );
  }

  if (scene === "rain") {
    return (
      <>
        <div
          className="absolute inset-0"
          style={{
            background:
              "linear-gradient(165deg, #0D1E31 0%, #16304B 42%, #112235 74%, #0D1422 100%)",
          }}
        />
        {/* Layered storm clouds */}
        <div
          className="ep-atmo-cloud absolute -inset-x-6 -top-6 h-52 opacity-75"
          style={{
            background:
              "radial-gradient(ellipse 65% 55% at 28% 30%, rgba(148, 189, 224, 0.26), transparent 68%), radial-gradient(ellipse 70% 60% at 75% 20%, rgba(117, 216, 232, 0.18), transparent 70%)",
          }}
        />
        {/* Subtle atmospheric rainfall streaks */}
        <div className="pointer-events-none absolute inset-0 overflow-hidden">
          {RAIN_STREAKS.map((drop, idx) => (
            <span
              key={idx}
              className="ep-atmo-rain-streak absolute top-0 w-px rounded-full bg-gradient-to-b from-transparent via-[#A6E9F4] to-transparent"
              style={{
                left: drop.left,
                height: drop.height,
                opacity: drop.opacity,
                animationDelay: drop.delay,
                animationDuration: drop.duration,
              }}
            />
          ))}
        </div>
      </>
    );
  }

  if (scene === "haze") {
    return (
      <>
        <div
          className="absolute inset-0"
          style={{
            background:
              "linear-gradient(170deg, #0C1A32 0%, #1F3E64 38%, #152B49 72%, #0B111C 100%)",
          }}
        />
        {/* Muted soft blue haze band + drifting cloud mist */}
        <div
          className="ep-atmo-haze absolute -inset-x-10 top-12 h-44 blur-2xl"
          style={{
            background:
              "radial-gradient(ellipse 90% 55% at 50% 50%, rgba(147, 197, 253, 0.24) 0%, rgba(117, 216, 232, 0.12) 48%, transparent 78%)",
          }}
        />
        <div
          className="ep-atmo-cloud absolute -inset-x-8 bottom-8 h-36 blur-xl opacity-55"
          style={{
            background:
              "radial-gradient(ellipse 75% 50% at 35% 60%, rgba(167, 180, 197, 0.22), transparent 72%)",
          }}
        />
      </>
    );
  }

  if (scene === "snow") {
    return (
      <>
        <div
          className="absolute inset-0"
          style={{
            background:
              "linear-gradient(165deg, #0A182B 0%, #15304E 48%, #0E1B2B 82%, #0D1422 100%)",
          }}
        />
        <div
          className="ep-atmo-cloud absolute inset-x-0 -top-6 h-44 opacity-60 blur-xl"
          style={{
            background:
              "radial-gradient(ellipse 75% 55% at 50% 25%, rgba(226, 238, 249, 0.24), transparent 72%)",
          }}
        />
        <div className="pointer-events-none absolute inset-0 overflow-hidden">
          {SNOW_FLAKES.map((flake, idx) => (
            <span
              key={idx}
              className="ep-atmo-snow-flake absolute top-0 rounded-full bg-[#E2EEF9]/80 blur-[0.4px]"
              style={{
                left: flake.left,
                width: flake.size,
                height: flake.size,
                animationDelay: flake.delay,
                animationDuration: flake.duration,
              }}
            />
          ))}
        </div>
      </>
    );
  }

  if (scene === "thunderstorm") {
    return (
      <>
        <div
          className="absolute inset-0"
          style={{
            background:
              "linear-gradient(168deg, #081220 0%, #10243C 45%, #0C1829 80%, #090D14 100%)",
          }}
        />
        <div
          className="ep-atmo-cloud absolute -inset-x-8 -top-4 h-52 opacity-80"
          style={{
            background:
              "radial-gradient(ellipse 68% 58% at 35% 28%, rgba(71, 102, 138, 0.34), transparent 70%), radial-gradient(ellipse 64% 52% at 72% 24%, rgba(167, 139, 250, 0.14), transparent 72%)",
          }}
        />
        {/* Restrained occasional lightning illumination */}
        <div
          className="ep-atmo-lightning pointer-events-none absolute inset-0"
          style={{
            background:
              "radial-gradient(circle at 68% 22%, rgba(224, 242, 254, 0.45), rgba(167, 139, 250, 0.16) 45%, transparent 72%)",
          }}
        />
        <div className="pointer-events-none absolute inset-0 overflow-hidden">
          {RAIN_STREAKS.slice(0, 6).map((drop, idx) => (
            <span
              key={idx}
              className="ep-atmo-rain-streak absolute top-0 w-px rounded-full bg-gradient-to-b from-transparent via-[#38BDF8]/80 to-transparent"
              style={{
                left: drop.left,
                height: drop.height,
                opacity: drop.opacity * 0.9,
                animationDelay: drop.delay,
                animationDuration: drop.duration,
              }}
            />
          ))}
        </div>
      </>
    );
  }

  if (scene === "cloudy") {
    return (
      <>
        <div
          className="absolute inset-0"
          style={{
            background:
              "linear-gradient(162deg, #0E1D31 0%, #19314A 46%, #122133 78%, #0D1422 100%)",
          }}
        />
        <div
          className="ep-atmo-cloud absolute -inset-x-8 top-0 h-48 blur-xl opacity-75"
          style={{
            background:
              "radial-gradient(ellipse 70% 55% at 30% 35%, rgba(167, 180, 197, 0.22), transparent 70%), radial-gradient(ellipse 65% 50% at 74% 25%, rgba(117, 216, 232, 0.14), transparent 72%)",
          }}
        />
      </>
    );
  }

  // Neutral loading / error / unavailable calm navy-slate atmosphere
  return (
    <div
      className="absolute inset-0"
      style={{
        background:
          "linear-gradient(160deg, #0D1624 0%, #111D2E 52%, #0D1422 100%)",
      }}
    />
  );
}

/**
 * Dynamic Weather Atmosphere Backdrop
 *
 * Strictly scoped to the Weather face of the selected-location card.
 * Crossfades smoothly between weather conditions (850ms) and pauses all
 * GPU animations when hidden or when reduced motion is preferred.
 */
export function WeatherAtmosphere({
  current,
  isLoading = false,
  error = null,
  isActive,
}: WeatherAtmosphereProps) {
  const resolved = resolveWeatherAtmosphere({ current, isLoading, error });
  const [activeLayer, setActiveLayer] = useState<SceneRenderKey>({
    scene: resolved.scene,
    isNight: resolved.isNight,
  });
  const [prevLayer, setPrevLayer] = useState<SceneRenderKey | null>(null);
  const [isFadingIn, setIsFadingIn] = useState<boolean>(false);
  const [isDocHidden, setIsDocHidden] = useState<boolean>(false);
  const cleanupRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    if (typeof document === "undefined") return;
    const updateVisibility = () => {
      setIsDocHidden(document.visibilityState === "hidden");
    };
    updateVisibility();
    document.addEventListener("visibilitychange", updateVisibility);
    return () => document.removeEventListener("visibilitychange", updateVisibility);
  }, []);

  useEffect(() => {
    if (
      activeLayer.scene === resolved.scene &&
      activeLayer.isNight === resolved.isNight
    ) {
      return;
    }

    setPrevLayer(activeLayer);
    setActiveLayer({ scene: resolved.scene, isNight: resolved.isNight });
    setIsFadingIn(false);

    const raf = requestAnimationFrame(() => {
      setIsFadingIn(true);
    });

    if (cleanupRef.current) clearTimeout(cleanupRef.current);
    cleanupRef.current = setTimeout(() => {
      setPrevLayer(null);
    }, 900);

    return () => {
      cancelAnimationFrame(raf);
      if (cleanupRef.current) clearTimeout(cleanupRef.current);
    };
  }, [resolved.scene, resolved.isNight, activeLayer]);

  const paused = !isActive || isDocHidden;

  return (
    <div
      aria-hidden="true"
      data-testid="weather-atmosphere"
      data-scene={activeLayer.scene}
      data-night={activeLayer.isNight ? "true" : "false"}
      data-animations-paused={paused ? "true" : "false"}
      className={`pointer-events-none absolute inset-0 overflow-hidden transition-opacity duration-300 motion-reduce:transition-none ${
        isActive ? "opacity-100" : "opacity-0"
      }`}
    >
      {/* Outgoing Weather Scene */}
      {prevLayer && (
        <div
          className={`absolute inset-0 transition-opacity duration-[850ms] ease-out motion-reduce:transition-none ${
            isFadingIn ? "opacity-0" : "opacity-100"
          }`}
        >
          <SceneBackdrop scene={prevLayer.scene} isNight={prevLayer.isNight} />
        </div>
      )}

      {/* Current Weather Scene */}
      <div
        className={`absolute inset-0 transition-all duration-[850ms] ease-[cubic-bezier(0.22,1,0.36,1)] motion-reduce:transition-none ${
          prevLayer
            ? isFadingIn
              ? "opacity-100 scale-100"
              : "opacity-0 scale-[1.02]"
            : "opacity-100 scale-100"
        }`}
      >
        <SceneBackdrop scene={activeLayer.scene} isNight={activeLayer.isNight} />
      </div>

      {/* Subtle atmospheric noise grain SVG to smooth dark gradient banding */}
      <svg className="absolute inset-0 h-full w-full opacity-[0.035] mix-blend-overlay">
        <filter id="ep-atmo-grain">
          <feTurbulence
            type="fractalNoise"
            baseFrequency="0.85"
            numOctaves="2"
            stitchTiles="stitch"
          />
        </filter>
        <rect width="100%" height="100%" filter="url(#ep-atmo-grain)" />
      </svg>

      {/* Dark Readability Scrim (guarantees high text contrast in all conditions) */}
      <div
        className="absolute inset-0"
        style={{
          background:
            "linear-gradient(180deg, rgba(8, 11, 16, 0.28) 0%, rgba(13, 18, 26, 0.56) 44%, rgba(13, 18, 26, 0.88) 100%)",
        }}
      />
    </div>
  );
}
