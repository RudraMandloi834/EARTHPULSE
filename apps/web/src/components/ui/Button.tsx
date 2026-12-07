import * as React from "react";
import { cn } from "@/lib/utils";

export interface ButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: "primary" | "secondary" | "outline" | "ghost";
  size?: "sm" | "md" | "lg";
}

export const Button = React.forwardRef<HTMLButtonElement, ButtonProps>(
  ({ className, variant = "primary", size = "md", children, ...props }, ref) => {
    const variantStyles = {
      primary:
        "ep-btn-primary font-medium transition-colors",
      secondary:
        "bg-neon-elevated text-neon-textPrimary hover:bg-midnight-inner/80 border border-neon-border",
      outline:
        "bg-transparent text-neon-cyan border border-neon-cyan/40 hover:border-neon-violet/65 hover:bg-neon-cyan/10",
      ghost:
        "bg-transparent text-neon-textSecondary hover:text-neon-textPrimary hover:bg-neon-elevated",
    };

    const sizeStyles = {
      sm: "px-3 py-1.5 text-xs rounded-md",
      md: "px-4 py-2 text-sm rounded-lg",
      lg: "px-6 py-3 text-base rounded-lg",
    };

    return (
      <button
        ref={ref}
        className={cn(
          "inline-flex items-center justify-center transition-colors duration-200 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-neon-cyan/55 disabled:opacity-45 disabled:pointer-events-none disabled:shadow-none",
          variantStyles[variant],
          sizeStyles[size],
          className
        )}
        {...props}
      >
        {children}
      </button>
    );
  }
);

Button.displayName = "Button";
