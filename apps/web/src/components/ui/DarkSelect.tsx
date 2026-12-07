"use client";

import React, { useState, useRef, useEffect, useId } from "react";
import { ChevronDown, Check } from "lucide-react";

export interface DarkSelectOption {
  value: string;
  label: string;
  prefix?: string;
}

interface DarkSelectProps {
  value: string;
  onChange: (value: string) => void;
  options: DarkSelectOption[];
  ariaLabel: string;
  testId?: string;
  placeholder?: string;
  className?: string;
  menuAlign?: "left" | "right";
}

/**
 * Accessible Midnight Orbit Dark Select
 *
 * Replaces inconsistent OS-native <select> popups (which often render low-contrast
 * white option lists) with an explicit dark listbox surface (#0B111A), high-contrast
 * labels (#F1F5F9), clear hover/selected highlights, and full keyboard navigation.
 */
export function DarkSelect({
  value,
  onChange,
  options,
  ariaLabel,
  testId,
  placeholder = "Select...",
  className = "",
  menuAlign = "left",
}: DarkSelectProps) {
  const [isOpen, setIsOpen] = useState(false);
  const [highlightedIndex, setHighlightedIndex] = useState<number>(() => {
    const idx = options.findIndex((o) => o.value === value);
    return idx >= 0 ? idx : 0;
  });
  const containerRef = useRef<HTMLDivElement>(null);
  const listboxId = useId();

  const selectedOption = options.find((o) => o.value === value);
  const displayLabel = selectedOption
    ? [selectedOption.prefix, selectedOption.label].filter(Boolean).join(" ")
    : placeholder;

  useEffect(() => {
    if (!isOpen) return;

    const handlePointerDown = (e: PointerEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setIsOpen(false);
      }
    };

    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        e.preventDefault();
        e.stopPropagation();
        setIsOpen(false);
      }
    };

    window.addEventListener("pointerdown", handlePointerDown, true);
    document.addEventListener("keydown", handleKeyDown, true);
    return () => {
      window.removeEventListener("pointerdown", handlePointerDown, true);
      document.removeEventListener("keydown", handleKeyDown, true);
    };
  }, [isOpen]);

  const handleToggle = () => {
    setIsOpen((prev) => {
      const next = !prev;
      if (next) {
        const idx = options.findIndex((o) => o.value === value);
        setHighlightedIndex(idx >= 0 ? idx : 0);
      }
      return next;
    });
  };

  const handleSelect = (nextValue: string) => {
    onChange(nextValue);
    setIsOpen(false);
  };

  const handleTriggerKeyDown = (e: React.KeyboardEvent<HTMLButtonElement>) => {
    if (e.key === "ArrowDown") {
      e.preventDefault();
      if (!isOpen) {
        setIsOpen(true);
        const idx = options.findIndex((o) => o.value === value);
        setHighlightedIndex(idx >= 0 ? idx : 0);
      } else {
        setHighlightedIndex((prev) => (options.length > 0 ? (prev + 1) % options.length : 0));
      }
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      if (!isOpen) {
        setIsOpen(true);
        const idx = options.findIndex((o) => o.value === value);
        setHighlightedIndex(idx >= 0 ? idx : 0);
      } else {
        setHighlightedIndex((prev) =>
          options.length > 0 ? (prev - 1 + options.length) % options.length : 0
        );
      }
    } else if (e.key === "Enter" || e.key === " ") {
      e.preventDefault();
      if (isOpen) {
        const chosen = options[highlightedIndex];
        if (chosen) {
          handleSelect(chosen.value);
        }
      } else {
        handleToggle();
      }
    } else if (e.key === "Escape" && isOpen) {
      e.preventDefault();
      e.stopPropagation();
      setIsOpen(false);
    }
  };

  return (
    <div ref={containerRef} className={`relative ${className}`}>
      <button
        type="button"
        role="combobox"
        aria-haspopup="listbox"
        aria-expanded={isOpen}
        aria-controls={listboxId}
        aria-label={ariaLabel}
        data-testid={testId}
        data-value={value}
        onClick={handleToggle}
        onKeyDown={handleTriggerKeyDown}
        className={`flex min-h-[44px] md:min-h-[36px] w-full items-center justify-between gap-2 rounded-xl border border-[#26344A] bg-[#080D18] px-3 text-left text-xs font-medium text-[#F4F7FF] transition-colors hover:border-[#38BDF8]/50 hover:bg-[#121B2C] focus:border-[#38BDF8] focus:outline-none focus:ring-2 focus:ring-[#8B5CF6]/40 ${
          isOpen ? "ep-gradient-border-active" : ""
        }`}
      >
        <span className="truncate">{displayLabel}</span>
        <ChevronDown
          className={`h-3.5 w-3.5 shrink-0 text-[#A5B2C8] transition-transform duration-150 ${
            isOpen ? "rotate-180 text-[#38BDF8]" : ""
          }`}
        />
      </button>

      {isOpen && (
        <div
          id={listboxId}
          role="listbox"
          aria-label={ariaLabel}
          data-testid={testId ? `${testId}-menu` : undefined}
          className={`absolute top-full mt-1.5 z-50 min-w-full w-max max-w-[min(86vw,300px)] max-h-60 overflow-y-auto overscroll-contain rounded-xl border border-[#26344A] bg-[#080D18] p-1 shadow-2xl ${
            menuAlign === "right" ? "right-0" : "left-0"
          }`}
        >
          {options.map((opt, idx) => {
            const isSelected = opt.value === value;
            const isHighlighted = idx === highlightedIndex;
            return (
              <button
                key={opt.value || "__all__"}
                type="button"
                role="option"
                aria-selected={isSelected}
                data-value={opt.value}
                onClick={() => handleSelect(opt.value)}
                onMouseEnter={() => setHighlightedIndex(idx)}
                className={`flex min-h-[42px] md:min-h-[36px] w-full items-center justify-between gap-2 rounded-lg px-3 py-2 text-left text-xs transition-colors ${
                  isSelected
                    ? "bg-[#121B2C] font-semibold text-[#38BDF8]"
                    : isHighlighted
                    ? "bg-[#0D1422] text-[#F4F7FF]"
                    : "text-[#F4F7FF] hover:bg-[#121B2C] hover:text-[#F4F7FF]"
                }`}
              >
                <span className="truncate">
                  {opt.prefix ? `${opt.prefix} ` : ""}
                  {opt.label}
                </span>
                {isSelected && <Check className="h-3.5 w-3.5 shrink-0 text-[#38BDF8]" />}
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}
