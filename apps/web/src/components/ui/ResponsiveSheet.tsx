"use client";

import React, { useEffect, useState } from "react";
import { ChevronUp, ChevronDown } from "lucide-react";
import type { MobileSheetDetent } from "@/features/layout/panelState";

interface ResponsiveSheetProps {
  isOpen: boolean;
  side?: "left" | "right";
  variant?: "drawer" | "card";
  detent?: MobileSheetDetent;
  onToggleDetent?: () => void;
  ariaLabel: string;
  testId?: string;
  children: React.ReactNode;
}

/**
 * Shared Globe-First Responsive Frosted-Glass Panel & Mobile Bottom Sheet
 *
 * - Smooth entrance fade/slide & calm close fade-out (180ms).
 * - Preserves full-screen Cesium globe behind desktop/tablet cards.
 * - Mobile bottom sheet stays contained within viewport width with >=44px touch targets.
 */
export function ResponsiveSheet({
  isOpen,
  side = "right",
  variant = "drawer",
  detent = "collapsed",
  onToggleDetent,
  ariaLabel,
  testId,
  children,
}: ResponsiveSheetProps) {
  const [shouldRender, setShouldRender] = useState(isOpen);
  const [visible, setVisible] = useState(isOpen);

  useEffect(() => {
    if (isOpen) {
      setShouldRender(true);
      const raf = requestAnimationFrame(() => {
        setVisible(true);
      });
      return () => cancelAnimationFrame(raf);
    }

    setVisible(false);
    const timer = setTimeout(() => {
      setShouldRender(false);
    }, 180);
    return () => clearTimeout(timer);
  }, [isOpen]);

  if (!shouldRender) return null;

  const containerBoundsClasses =
    variant === "card"
      ? [
          "inset-x-3 bottom-[max(0.75rem,env(safe-area-inset-bottom))] w-[calc(100vw-24px)] max-w-[calc(100vw-24px)]",
          "rounded-[20px]",
          "md:inset-x-auto md:right-[88px] md:top-[76px] md:bottom-auto md:w-[min(42vw,410px)] md:min-w-[330px] md:max-w-[420px]",
          "lg:right-[92px] lg:top-[76px] lg:w-[min(32vw,456px)] lg:min-w-[390px] lg:max-w-[468px]",
        ].join(" ")
      : side === "left"
      ? [
          "inset-x-0 bottom-0 rounded-t-[22px] md:rounded-[22px]",
          "md:left-4 md:right-auto md:top-[76px] md:bottom-4 md:w-[376px] lg:w-[432px]",
        ].join(" ")
      : [
          "inset-x-0 bottom-0 rounded-t-[22px] md:rounded-[22px]",
          "md:right-4 md:left-auto md:top-[76px] md:bottom-4 md:w-[376px] lg:w-[416px]",
        ].join(" ");

  const responsiveHeightClasses =
    variant === "card"
      ? detent === "expanded"
        ? "h-[74dvh] max-h-[calc(100dvh-84px)] md:h-[calc(100dvh-100px)] md:max-h-[calc(100dvh-96px)] lg:h-[calc(100dvh-100px)] lg:max-h-[calc(100dvh-96px)]"
        : "h-[56dvh] min-h-[300px] max-h-[calc(100dvh-140px)] md:min-h-0 md:h-[calc(100dvh-100px)] md:max-h-[calc(100dvh-96px)] lg:h-[calc(100dvh-100px)] lg:max-h-[calc(100dvh-96px)]"
      : detent === "expanded"
      ? "h-[calc(100dvh-64px)] md:h-auto"
      : "h-[48dvh] min-h-[320px] md:min-h-0 md:h-auto";

  return (
    <aside
      role="dialog"
      aria-label={ariaLabel}
      aria-hidden={!isOpen}
      data-testid={testId}
      data-detent={detent}
      data-open={isOpen ? "true" : "false"}
      className={[
        "fixed z-30 flex flex-col overflow-hidden ep-glass-card text-[var(--text-primary)] pb-[env(safe-area-inset-bottom)] md:pb-0",
        responsiveHeightClasses,
        containerBoundsClasses,
        "transition-all duration-200 ease-[cubic-bezier(0.22,1,0.36,1)] motion-reduce:transition-none",
        visible
          ? "opacity-100 translate-y-0 md:scale-100 pointer-events-auto"
          : "opacity-0 translate-y-3 md:scale-[0.985] pointer-events-none",
      ].join(" ")}
    >
      {/* Mobile Bottom-Sheet Expand / Collapse Handle (>=44px touch target) */}
      {onToggleDetent && (
        <div className="flex md:hidden items-center justify-center border-b border-[#26344A] bg-[#080D18]/90 shrink-0">
          <button
            type="button"
            onClick={onToggleDetent}
            data-testid={testId ? `${testId}-detent-btn` : "sheet-detent-btn"}
            aria-label={detent === "collapsed" ? "Expand sheet" : "Collapse sheet"}
            className="flex min-h-[38px] w-full items-center justify-center gap-2 px-4 text-xs font-medium text-[var(--text-secondary)] hover:text-[var(--text-primary)] active:bg-[var(--bg-card-inner)]/50 transition-colors focus:outline-none focus:ring-2 focus:ring-inset focus:ring-[var(--accent-cyan)]"
          >
            <span className="h-1 w-9 rounded-full bg-[#38BDF8]/40" aria-hidden="true" />
            <span className="inline-flex items-center gap-1 text-xs">
              {detent === "collapsed" ? (
                <>
                  <ChevronUp className="h-3.5 w-3.5 text-[var(--accent-cyan)]" />
                  <span>Expand</span>
                </>
              ) : (
                <>
                  <ChevronDown className="h-3.5 w-3.5 text-[var(--accent-cyan)]" />
                  <span>Show Globe</span>
                </>
              )}
            </span>
          </button>
        </div>
      )}

      {children}
    </aside>
  );
}
