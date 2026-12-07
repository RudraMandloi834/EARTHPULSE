import * as React from "react";
import { cn } from "@/lib/utils";

export interface BadgeProps extends React.HTMLAttributes<HTMLSpanElement> {
  variant?: "neutral" | "cyan" | "blue" | "violet" | "pink" | "warning" | "critical" | "success";
}

export function Badge({
  className,
  variant = "neutral",
  children,
  ...props
}: BadgeProps) {
  const variantStyles = {
    neutral: "bg-neon-elevated text-neon-textSecondary border-neon-border",
    cyan: "bg-neon-cyan/12 text-neon-cyan border-neon-cyan/35",
    blue: "bg-neon-blue/15 text-neon-cyan border-neon-blue/40",
    violet: "bg-neon-violet/15 text-[#C4B5FD] border-neon-violet/40",
    pink: "bg-neon-pink/15 text-[#F9A8D4] border-neon-pink/40",
    warning: "bg-pulse-warning/12 text-pulse-warning border-pulse-warning/35",
    critical: "bg-pulse-critical/12 text-pulse-critical border-pulse-critical/35",
    success: "bg-pulse-success/12 text-pulse-success border-pulse-success/35",
  };

  return (
    <span
      className={cn(
        "inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-medium border tracking-wide uppercase",
        variantStyles[variant],
        className
      )}
      {...props}
    >
      {children}
    </span>
  );
}
