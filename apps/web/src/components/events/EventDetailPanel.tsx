"use client";

import React, { useEffect, useState } from "react";
import { EarthPulseEvent } from "@/features/events/demoEvents";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import {
  X,
  Navigation,
  ShieldCheck,
  Clock,
  MapPin,
  AlertCircle,
  Radio,
  ExternalLink,
  ChevronDown,
  ChevronUp,
  Layers,
  Gauge,
  CalendarClock,
  Sparkles,
  CloudSun,
} from "lucide-react";

interface EventDetailPanelProps {
  event: EarthPulseEvent | null;
  onClose: () => void;
  onFlyTo: (event: EarthPulseEvent) => void;
  onInspectEnvironment?: (coords: { lat: number; lon: number }) => void;
}

export function EventDetailPanel({
  event,
  onClose,
  onFlyTo,
  onInspectEnvironment,
}: EventDetailPanelProps) {
  const [showMetadata, setShowMetadata] = useState(false);

  // Close on Escape key press
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        onClose();
      }
    };
    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [onClose]);

  if (!event) return null;

  const severityBadge = {
    critical: <Badge variant="critical" className="normal-case font-medium">Critical</Badge>,
    high: <Badge variant="warning" className="normal-case font-medium">High Priority</Badge>,
    medium: <Badge variant="cyan" className="normal-case font-medium">Standard</Badge>,
    low: <Badge variant="neutral" className="normal-case font-medium">Advisory</Badge>,
  }[event.severity];

  const veracityBadge = {
    confirmed: (
      <Badge variant="success" className="gap-1 normal-case font-medium">
        <ShieldCheck className="h-3 w-3" /> Confirmed
      </Badge>
    ),
    reported: (
      <Badge variant="cyan" className="gap-1 normal-case font-medium">
        <Radio className="h-3 w-3" /> Reported
      </Badge>
    ),
    unverified: (
      <Badge variant="warning" className="gap-1 normal-case font-medium">
        <AlertCircle className="h-3 w-3" /> Unverified
      </Badge>
    ),
  }[event.veracity];

  const occurredDate = new Date(event.eventTime || event.timestamp);
  const publishedDate = event.publishedAt ? new Date(event.publishedAt) : null;
  const retrievedDate = event.retrievedAt ? new Date(event.retrievedAt) : null;
  const validFromDate = event.validFrom ? new Date(event.validFrom) : null;
  const validUntilDate = event.validUntil ? new Date(event.validUntil) : null;

  const isAlertExpired = validUntilDate ? validUntilDate.getTime() < Date.now() : false;

  return (
    <aside
      className="ep-gradient-border fixed inset-x-0 bottom-0 z-40 max-h-[85vh] overflow-y-auto rounded-t-2xl border-t border-[#26344A] bg-[#0D1422]/96 p-5 backdrop-blur-xl shadow-2xl transition-all duration-300 sm:absolute sm:inset-y-auto sm:right-6 sm:top-4 sm:max-h-[calc(100vh-140px)] sm:w-96 sm:rounded-2xl sm:border sm:border-[#26344A] sm:shadow-2xl no-scrollbar animate-in fade-in slide-in-from-right-4"
      aria-label="Event Details"
      role="dialog"
      aria-modal="true"
    >
      {/* Mobile drag handle indicator */}
      <div className="mx-auto mb-3 h-1 w-12 rounded-full bg-[#26344A] sm:hidden" />

      {/* Header bar */}
      <div className="flex items-start justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          {severityBadge}
          {veracityBadge}
          {event.lifecycleStatus && (
            <span className="rounded-full bg-[#121B2C] px-2 py-0.5 text-[10px] text-[#A5B2C8] border border-[#26344A] capitalize">
              {event.lifecycleStatus.toLowerCase()}
            </span>
          )}
        </div>
        <button
          onClick={onClose}
          aria-label="Close event details"
          className="rounded-lg p-1.5 text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#F4F7FF] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
        >
          <X className="h-4 w-4" />
        </button>
      </div>

      {/* Title */}
      <h3 className="mt-3 text-base sm:text-lg font-bold tracking-tight text-[#F4F7FF] leading-snug">
        {event.title}
      </h3>

      {/* Provenance Banner */}
      {event.isSimulatedDemo && (
        <div className="mt-2.5 rounded-lg border border-pulse-warning/30 bg-pulse-warning/10 px-3 py-1.5 text-xs text-pulse-warning flex items-center gap-2">
          <AlertCircle className="h-3.5 w-3.5 shrink-0" />
          <span>Sample demonstration record — Not an active real-world incident.</span>
        </div>
      )}

      {/* Summary Narrative */}
      <p className="mt-3 text-xs sm:text-sm leading-relaxed text-slate-secondary">
        {event.summary}
      </p>

      {/* Physical Measurements & Classification */}
      {(event.measurementValue !== undefined && event.measurementValue !== null || event.rawSeverity || event.eventType) && (
        <div className="mt-3 flex flex-wrap gap-1.5 text-xs">
          {event.eventType && (
            <div className="flex items-center gap-1 rounded-md border border-midnight-subtle bg-midnight-elevated/50 px-2 py-0.5 text-[11px] text-slate-primary capitalize">
              <Sparkles className="h-3 w-3 text-pulse-cyan" />
              <span>{event.eventType.replace(/_/g, " ")}</span>
            </div>
          )}

          {event.measurementValue !== undefined && event.measurementValue !== null && (
            <div className="flex items-center gap-1 rounded-md border border-midnight-subtle bg-midnight-elevated/50 px-2 py-0.5 text-[11px] text-slate-primary">
              <Gauge className="h-3 w-3 text-pulse-success" />
              <span className="font-semibold text-slate-primary">
                {event.measurementValue.toLocaleString()} {event.measurementUnit || ""}
              </span>
            </div>
          )}

          {event.rawSeverity && (
            <div className="flex items-center gap-1 rounded-md border border-midnight-subtle bg-midnight-elevated/50 px-2 py-0.5 text-[11px] text-slate-secondary">
              <span>Severity:</span>
              <span className="font-medium text-slate-primary">{event.rawSeverity}</span>
            </div>
          )}
        </div>
      )}

      {/* Alert Validity Window (if present) */}
      {(event.validFrom || event.validUntil) && (
        <div className="mt-3 rounded-xl border border-midnight-subtle bg-midnight-elevated/30 p-2.5 text-xs">
          <div className="flex items-center justify-between text-[10px] uppercase font-medium text-slate-secondary mb-1">
            <span className="flex items-center gap-1">
              <CalendarClock className="h-3 w-3 text-pulse-warning" />
              Alert Schedule
            </span>
            <span className={isAlertExpired ? "text-slate-muted" : "text-pulse-cyan font-semibold"}>
              {isAlertExpired ? "Expired" : "Active"}
            </span>
          </div>
          <div className="flex items-center justify-between font-mono text-[11px] text-slate-primary">
            <span>{validFromDate ? validFromDate.toLocaleDateString(undefined, { month: "short", day: "numeric", hour: "2-digit", minute: "2-digit" }) : "Immediate"}</span>
            <span className="text-slate-muted mx-1">→</span>
            <span>{validUntilDate ? validUntilDate.toLocaleDateString(undefined, { month: "short", day: "numeric", hour: "2-digit", minute: "2-digit" }) : "Indefinite"}</span>
          </div>
        </div>
      )}

      {/* Core Location & Time Details */}
      <div className="mt-4 space-y-2 border-t border-midnight-subtle/80 pt-3 text-xs">
        <div className="flex items-center justify-between text-slate-secondary">
          <span className="flex items-center gap-1.5">
            <MapPin className="h-3.5 w-3.5 text-pulse-cyan" />
            Coordinates:
          </span>
          <span className="font-mono text-slate-primary">
            {event.latitude.toFixed(2)}°, {event.longitude.toFixed(2)}°
          </span>
        </div>

        {event.altitudeMeters !== undefined && (
          <div className="flex items-center justify-between text-slate-secondary">
            <span className="flex items-center gap-1.5">
              <Layers className="h-3.5 w-3.5 text-pulse-violet" />
              Altitude:
            </span>
            <span className="font-mono text-slate-primary">
              {(event.altitudeMeters / 1000).toFixed(1)} km
            </span>
          </div>
        )}

        <div className="flex items-center justify-between text-slate-secondary">
          <span className="flex items-center gap-1.5">
            <Clock className="h-3.5 w-3.5 text-pulse-cyan" />
            Time Recorded:
          </span>
          <span className="font-mono text-slate-primary text-[11px]">
            {isNaN(occurredDate.getTime())
              ? "Unknown"
              : occurredDate.toLocaleDateString(undefined, {
                  month: "short",
                  day: "numeric",
                  year: "numeric",
                  hour: "2-digit",
                  minute: "2-digit",
                  timeZone: "UTC",
                }) + " UTC"}
          </span>
        </div>
      </div>

      {/* Expandable Technical Timestamps */}
      <div className="mt-3">
        <button
          onClick={() => setShowMetadata(!showMetadata)}
          className="flex items-center gap-1 text-[11px] text-slate-secondary hover:text-slate-primary transition-colors"
        >
          {showMetadata ? <ChevronUp className="h-3 w-3" /> : <ChevronDown className="h-3 w-3" />}
          <span>{showMetadata ? "Hide provenance details" : "Show provenance details"}</span>
        </button>

        {showMetadata && (
          <div className="mt-2 rounded-xl border border-midnight-subtle bg-midnight-elevated/40 p-2.5 text-[11px] space-y-1.5 animate-in fade-in duration-150">
            {publishedDate && !isNaN(publishedDate.getTime()) && (
              <div className="flex items-center justify-between">
                <span className="text-slate-secondary">Published by Source:</span>
                <span className="font-mono text-slate-primary">{publishedDate.toISOString()}</span>
              </div>
            )}
            {retrievedDate && !isNaN(retrievedDate.getTime()) && (
              <div className="flex items-center justify-between">
                <span className="text-slate-secondary">Synchronized:</span>
                <span className="font-mono text-slate-primary">{retrievedDate.toISOString()}</span>
              </div>
            )}
            <div className="flex items-center justify-between">
              <span className="text-slate-secondary">Record ID:</span>
              <span className="font-mono text-slate-primary truncate max-w-[150px]">{event.id}</span>
            </div>
          </div>
        )}
      </div>

      {/* Source Attribution & Link */}
      <div className="mt-3.5 flex items-center justify-between border-t border-midnight-subtle/80 pt-3 text-xs text-slate-secondary">
        <span>Data source:</span>
        {event.sourceUrl ? (
          <a
            href={event.sourceUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="text-right text-pulse-cyan font-medium truncate max-w-[200px] hover:underline flex items-center gap-1 justify-end focus:outline-none focus:ring-1 focus:ring-pulse-cyan rounded"
          >
            <span className="truncate">{event.source || event.sourceName}</span>
            <ExternalLink className="h-3 w-3 shrink-0" />
          </a>
        ) : (
          <span className="text-right text-slate-primary font-medium truncate max-w-[200px]">
            {event.source || event.sourceName}
          </span>
        )}
      </div>

      {/* Action Buttons */}
      <div className="mt-4 flex gap-2">
        <Button
          onClick={() => onFlyTo(event)}
          variant="primary"
          className="flex-1 gap-2 text-xs py-2"
        >
          <Navigation className="h-3.5 w-3.5" />
          Fly to Location
        </Button>
        {onInspectEnvironment && (
          <Button
            onClick={() => onInspectEnvironment({ lat: event.latitude, lon: event.longitude })}
            variant="secondary"
            className="gap-1.5 text-xs py-2"
            title="Inspect weather and atmospheric conditions at location"
          >
            <CloudSun className="h-3.5 w-3.5 text-[#38BDF8]" />
            Weather
          </Button>
        )}
      </div>
    </aside>
  );
}
