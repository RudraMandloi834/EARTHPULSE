import React from "react";
import { AlertTriangle, Compass, MonitorOff } from "lucide-react";
import { Badge } from "@/components/ui/Badge";
import { Card } from "@/components/ui/Card";
import { EarthPulseEvent } from "@/features/events/demoEvents";

interface WebGLFallbackProps {
  onSelectEvent?: (event: EarthPulseEvent) => void;
  selectedEventId?: string | null;
  events?: EarthPulseEvent[];
}

export function WebGLFallback({ onSelectEvent, selectedEventId, events = [] }: WebGLFallbackProps) {
  const visibleEvents = events.filter((event) => !event.isSimulatedDemo).slice(0, 24);
  return (
    <div className="relative flex h-full w-full flex-col items-center justify-center bg-midnight p-6 text-center overflow-y-auto">
      <div className="max-w-2xl flex flex-col items-center my-auto">
        <div className="mb-4 flex h-14 w-14 items-center justify-center rounded-2xl border border-pulse-warning/40 bg-midnight-elevated text-pulse-warning shadow-glow-subtle">
          <MonitorOff className="h-7 w-7" />
        </div>

        <Badge variant="warning" className="mb-3">
          <AlertTriangle className="h-3 w-3" />
          WebGL Hardware Acceleration Required
        </Badge>

        <h2 className="text-2xl font-bold tracking-tight text-slate-primary">
          3D Globe Viewport Unavailable
        </h2>
        <p className="mt-2 text-sm text-slate-secondary leading-relaxed max-w-lg">
          Your browser or display environment does not currently have WebGL hardware acceleration enabled.
          EARTHPULSE utilizes CesiumJS and WebGL 2.0 shaders to render the interactive 3D Earth.
        </p>

        <div className="mt-6 flex flex-wrap gap-2 justify-center text-xs text-slate-secondary">
          <span className="rounded-md border border-midnight-subtle bg-midnight-surface px-3 py-1">
            Ensure GPU acceleration is enabled in your browser settings
          </span>
          <span className="rounded-md border border-midnight-subtle bg-midnight-surface px-3 py-1">
            Update graphics card display drivers
          </span>
        </div>

        {/* 2D Fallback Event List */}
        <div className="mt-8 w-full text-left">
          <div className="flex items-center justify-between mb-3 border-b border-midnight-subtle pb-2">
            <span className="text-xs uppercase tracking-wider text-slate-secondary">
              Available Events (2D Fallback)
            </span>
            <Badge variant="cyan">{visibleEvents.length} Events</Badge>
          </div>

          {visibleEvents.length === 0 ? (
            <p className="rounded-md border border-midnight-subtle bg-midnight-surface px-3 py-4 text-xs text-slate-secondary">
              No verified hazard events are available right now. The globe will populate as soon as
              the next scheduled ingestion run completes.
            </p>
          ) : (
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            {visibleEvents.map((event) => {
              const isSelected = selectedEventId === event.id;
              return (
                <Card
                  key={event.id}
                  onClick={() => onSelectEvent?.(event)}
                  accent={isSelected}
                  className={`cursor-pointer text-xs transition-all ${
                    isSelected
                      ? "bg-[#121B2C] shadow-glow-violet"
                      : "hover:border-[#8B5CF6]/50"
                  }`}
                >
                  <div className="flex items-center justify-between gap-2 mb-1">
                    <span className="font-semibold text-slate-primary truncate">{event.title}</span>
                    <Badge
                      variant={
                        event.severity === "critical"
                          ? "critical"
                          : event.severity === "high"
                          ? "warning"
                          : "cyan"
                      }
                    >
                      {event.severity}
                    </Badge>
                  </div>
                  <p className="text-slate-secondary line-clamp-2 mt-1">{event.summary}</p>
                  <div className="mt-2 flex items-center justify-between text-[10px] text-slate-secondary">
                    <span>
                      {event.latitude.toFixed(2)}°, {event.longitude.toFixed(2)}°
                    </span>
                    <span className="uppercase tracking-wider text-pulse-cyan">
                      {event.veracity}
                    </span>
                  </div>
                </Card>
              );
            })}
          </div>
          )}
        </div>
      </div>
    </div>
  );
}
