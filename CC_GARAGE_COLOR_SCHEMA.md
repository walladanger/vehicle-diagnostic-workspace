# CC Garage AI — Color Profile & Design Schema

Premium workshop-inspired automotive aesthetic. Dark graphite / gunmetal / black base with metallic accents, red highlights, and amber warning tones. All values are HSL (as used in `index.css`).

## Core Palette

| Token | HSL | Hex (approx) | Usage |
|---|---|---|---|
| Background | `220 15% 8%` | `#11131a` | App background (near-black graphite) |
| Foreground | `220 10% 92%` | `#e8eaee` | Primary text |
| Card | `220 14% 11%` | `#181a20` | Card surfaces |
| Popover | `220 14% 11%` | `#181a20` | Popovers/menus |
| Primary (Red) | `0 72% 51%` | `#dc2626` | Brand red / CTA / accents |
| Primary Foreground | `0 0% 100%` | `#ffffff` | Text on red |
| Secondary | `220 12% 16%` | `#22252d` | Secondary surfaces |
| Muted | `220 12% 14%` | `#1e2027` | Muted surfaces |
| Muted Foreground | `220 10% 55%` | `#83878f` | Subtle text |
| Accent | `220 12% 18%` | `#272a33` | Hover / accent surfaces |
| Border | `220 12% 18%` | `#272a33` | Dividers |
| Input | `220 12% 16%` | `#22252d` | Form fields |
| Ring | `0 72% 51%` | `#dc2626` | Focus ring |
| Destructive | `0 84% 60%` | `#ef4444` | Errors |

## Automotive Accents

| Token | HSL | Hex | Usage |
|---|---|---|---|
| Gunmetal | `220 12% 22%` | `#2f333e` | Metallic mid-tone |
| Gunmetal Fg | `220 10% 75%` | `#bbbdc4` | Text on gunmetal |
| Metallic | `220 8% 35%` | `#535861` | Brushed metallic accent |
| Amber (Warning) | `38 92% 50%` | `#f59e0b` | Cautions / warnings |
| Amber Fg | `38 92% 15%` | `#492b04` | Text on amber |
| Success | `142 71% 45%` | `#22c55e` | OK / healthy status |
| Success Fg | `142 71% 95%` | `#e6faee` | Text on success |

## Sidebar (Deeper Graphite)

| Token | HSL | Hex |
|---|---|---|
| Sidebar Background | `220 15% 6%` | `#0d0f14` |
| Sidebar Foreground | `220 10% 75%` | `#bbbdc4` |
| Sidebar Primary | `0 72% 51%` | `#dc2626` |
| Sidebar Accent | `220 12% 12%` | `#1a1c22` |
| Sidebar Border | `220 12% 14%` | `#1e2027` |

## Gradients

- **Metallic card**: `linear-gradient(135deg, hsl(220 12% 12%) 0%, hsl(220 12% 15%) 50%, hsl(220 12% 12%) 100%)`
- **Hero**: `linear-gradient(180deg, hsl(220 15% 8%) 0%, hsl(220 14% 11%) 100%)`
- **Red glow**: `radial-gradient(ellipse at center, hsl(0 72% 51% / 0.15) 0%, transparent 70%)`
- **Red text gradient**: `linear-gradient(135deg, hsl(0 72% 51%) 0%, hsl(0 72% 65%) 100%)`

## Shadows / Effects

- **Card shadow**: `0 4px 24px -4px hsl(0 0% 0% / 0.4)`
- **Red glow**: `0 0 20px -5px hsl(0 72% 51% / 0.3)`
- **Amber glow**: `0 0 20px -5px hsl(38 92% 50% / 0.3)`

## Typography

- **Sans**: `Inter` (weights 300–900) — UI, headings, body
- **Mono**: `JetBrains Mono` (weights 400–600) — VIN, specs, DTC codes, technical data

## Radius

- Base: `0.5rem` (`--radius`)
- `lg` = radius, `md` = radius − 2px, `sm` = radius − 4px

## Design Principles

- Dark, high-contrast, dashboard/instrument-cluster inspired.
- Red is *accent only* — never dominant. Use for CTAs, active nav, alerts, and brand mark.
- Amber for warnings/cautions; success green sparingly for confirmed states.
- Metallic gradient cards evoke brushed aluminum panels.
- Monospace for anything resembling telemetry, codes, or specs.
