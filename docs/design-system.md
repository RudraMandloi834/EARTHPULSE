# EARTHPULSE Design System: Midnight Orbit

## 1. Visual Direction & Philosophy

**Brand Name**: EARTHPULSE  
**Visual Theme**: **Midnight Orbit**  
**Aesthetic Core**: Cinematic, minimal, realistic, and premium.

EARTHPULSE is designed from the perspective of an orbital reconnaissance platform observing Earth at night and day. It deliberately rejects the noisy, banner-heavy visual clutter of legacy news websites and avoid garish cyberpunk neon aesthetics. 

### Core Tenets
1. **Globe-First Restraint**: The 3D Earth is the hero element. UI components exist as refined, translucent heads-up-display (HUD) layers that frame, rather than obscure, the planetary surface.
2. **Realistic Naturalism**: The globe uses authentic satellite imagery, true-to-life bathymetry, photorealistic atmosphere scattering, and accurate day/night terminators. Atmospheric lighting is restrained, using a crisp cyan horizon rim.
3. **Information Hierarchy & Veracity**: Every interface element serves cognitive clarity. Event criticality, provenance status (Confirmed, Reported, Unverified), and temporal tags are instantly distinguishable through calibrated typography and semantic colors.

---

## 2. Official Color Palette

### Base & Surface Hierarchy
| Token Name | Hex Code | Role & Usage |
| :--- | :--- | :--- |
| **Background** | `#05070B` | Deep space canvas, root body background |
| **Secondary Background** | `#0A1020` | Secondary backdrops, footer background, nested sections |
| **Surface** | `#101827` | Base card backgrounds, control bars, dialogs |
| **Elevated Surface** | `#172235` | Active modal layers, popovers, elevated cards |
| **Subtle Border** | `#263449` | Subtle structural dividers, hairline borders |

### Semantic Accent Colors
| Token Name | Hex Code | Role & Usage |
| :--- | :--- | :--- |
| **Primary Accent** | `#35D8FF` | Atmospheric cyan rim, active indicators, primary CTAs |
| **Secondary Accent** | `#8BE9FF` | Cyan highlights, hover states, secondary accents |
| **Space Violet** | `#A78BFA` | Deep space telemetry, satellite orbits, scientific markers |
| **Success** | `#4ADE80` | Confirmed veracity, nominal operational status, healthy API |
| **Warning** | `#FFB454` | Developing situations, unverified reports, weather alerts |
| **Critical** | `#FF5263` | Severe natural disasters, confirmed casualties, critical outages |

### Typography & Neutrals
| Token Name | Hex Code | Role & Usage |
| :--- | :--- | :--- |
| **Primary Text** | `#F1F5F9` | High-contrast headings, active values, primary reading text |
| **Secondary Text** | `#94A3B8` | Subtitles, metadata, timestamps, non-active states |

---

## 3. Typography Rules

- **Display & Body Font**: `Inter`, `-apple-system`, `sans-serif`
  - High legibility at small sizes (11px–13px) for dense telemetry.
  - Generous letter-spacing for uppercase badges (`tracking-wider`, `tracking-widest`).
- **Telemetry & Monospace Font**: `JetBrains Mono`, `monospace`
  - Used for coordinates (`37.7749° N, 122.4194° W`), ISO timestamps (`2026-10-31T12:00:00Z`), and numeric metrics.

---

## 4. UI Components & Tokens

### Glassmorphism & Translucency
- Modals, headers, and sidebars utilize backdrop blurring (`backdrop-blur-md` or `backdrop-blur-lg`) with 85–92% opacity on `#05070B` or `#101827`.
- Borders are consistently 1px solid using `border-midnight-subtle` (`#263449`).

### Atmospheric Glow
- Focused elements and primary badges employ restrained box-shadows:
  - `shadow-glow-cyan`: `0 0 20px -5px rgba(53, 216, 255, 0.3)`
  - `shadow-glow-subtle`: `0 0 15px -3px rgba(16, 24, 39, 0.8)`

---

## 5. Planetary Rendering Standards (For Phase 1+)

- **Imagery**: Natural true-color Blue Marble / Landsat composites.
- **Lighting**: Realistic directional sun lighting with smooth penumbra along the terminator line.
- **Atmosphere**: Thin, realistic Rayleigh atmospheric scattering with cyan rim glow (`#35D8FF`), avoiding over-saturated blue haze.
- **Motion**: Cubic bezier camera transitions (`cubic-bezier(0.16, 1, 0.3, 1)`) with inertia damping to prevent abrupt stops or disorientation.
