import * as React from "react";
import { cn } from "@/lib/utils";

export interface CardProps extends React.HTMLAttributes<HTMLDivElement> {
  elevated?: boolean;
  accent?: boolean;
}

export function Card({
  className,
  elevated = false,
  accent = false,
  children,
  ...props
}: CardProps) {
  return (
    <div
      className={cn(
        "rounded-xl border border-neon-border p-5 transition-colors duration-200",
        elevated ? "bg-neon-elevated shadow-glow-subtle" : "bg-neon-card",
        accent ? "ep-gradient-border" : "",
        className
      )}
      {...props}
    >
      {children}
    </div>
  );
}
