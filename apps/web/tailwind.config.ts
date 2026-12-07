import type { Config } from "tailwindcss";

const config: Config = {
  content: [
    "./src/pages/**/*.{js,ts,jsx,tsx,mdx}",
    "./src/components/**/*.{js,ts,jsx,tsx,mdx}",
    "./src/app/**/*.{js,ts,jsx,tsx,mdx}",
    "./src/features/**/*.{js,ts,jsx,tsx,mdx}",
  ],
  theme: {
    extend: {
      colors: {
        midnight: {
          DEFAULT: "#050711", // Deep obsidian background
          secondary: "#080D18", // Secondary dark background
          surface: "#0D1422", // Card surface
          elevated: "#121B2C", // Elevated surface / popovers
          subtle: "#26344A", // Refined border
          muted: "#1B2638", // Muted inner border
        },
        pulse: {
          cyan: "#38BDF8", // Electric cyan primary accent
          blue: "#3B82F6", // Electric blue secondary accent
          cyanLight: "#7DD3FC", // Soft cyan hover
          violet: "#8B5CF6", // Electric violet accent
          magenta: "#D946EF", // Magenta transition
          pink: "#F472D0", // Restrained neon pink highlight
          warning: "#FBBF24", // Warm amber warning status
          critical: "#F87171", // Refined red critical alert
          success: "#34D399", // Soft emerald success status
        },
        neon: {
          bg: "#050711",
          secondary: "#080D18",
          card: "#0D1422",
          elevated: "#121B2C",
          border: "#26344A",
          borderMuted: "#1B2638",
          cyan: "#38BDF8",
          blue: "#3B82F6",
          violet: "#8B5CF6",
          magenta: "#D946EF",
          pink: "#F472D0",
          textPrimary: "#F4F7FF",
          textSecondary: "#A5B2C8",
        },
        slate: {
          primary: "#F4F7FF", // Primary text
          secondary: "#A5B2C8", // Secondary text
          muted: "#7C8CA8", // Muted metadata text (accessible on dark surfaces)
        },
      },
      fontFamily: {
        sans: ["var(--font-inter)", "system-ui", "-apple-system", "sans-serif"],
        mono: ["var(--font-jetbrains-mono)", "monospace"],
      },
      boxShadow: {
        "glow-cyan": "0 0 14px -3px rgba(56, 189, 248, 0.25)",
        "glow-violet": "0 0 14px -3px rgba(139, 92, 246, 0.28)",
        "glow-subtle": "0 8px 24px -4px rgba(5, 7, 17, 0.75)",
      },
    },
  },
  plugins: [],
};

export default config;
