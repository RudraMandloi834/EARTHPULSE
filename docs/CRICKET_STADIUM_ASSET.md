# Cricket Stadium Image Asset

## Asset

- **File:** `cricket-stadium-floodlights.jpg`
- **Stored at:** `apps/web/public/assets/cricket-stadium-floodlights.jpg`
- **Format:** JPEG (original, unmodified)
- **Dimensions:** 4096 x 2304 (aspect ratio 1.78 ≈ 16:9; width 4096 ≥ 1920)

## Source

- **Repository:** Wikimedia Commons
- **File page:** https://commons.wikimedia.org/wiki/File:Barsapara_Cricket_Stadium_match_under_floodlights.jpg
- **Direct file URL:** https://upload.wikimedia.org/wikipedia/commons/8/81/Barsapara_Cricket_Stadium_match_under_floodlights.jpg

## Creator / License

- **Author:** Javs1233 (credit line on Commons: "By Mobile")
- **License:** CC BY-SA 4.0
- **License URL:** https://creativecommons.org/licenses/by-sa/4.0
- **Attribution required:** yes (share-alike)

Attribution text (suggested):

> "Barsapara Cricket Stadium match under floodlights" by Javs1233, Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0).

## Verification notes

Checks performed on the downloaded original:

- **Dimensions:** 4096 x 2304 (16:9, ≥ 1920 px wide).
- **Wide / 16:9:** aspect ratio 1.78 (16:9 family).
- **Floodlights:** file name and Commons description ("match under floodlights"); bright light sources detected in the upper frame region.
- **Green pitch:** pixel analysis of the lower frame region found the green pitch area (bottom third ≈ 76% green-dominant pixels).
- **Time of day:** upper frame region is predominantly dark (night-like), consistent with floodlit stadium play.

Not verifiable without visual inspection (no OCR/viewer available in the audit environment):

- Whether a specific player is identifiable in the frame (file is described as a "match" under floodlights).
- Presence of watermarks, text, logos, or scoreboards (no OCR performed).

Alternatives considered (all verified as properly licensed, but none satisfied the full brief better):

| Candidate | Source | License | Dimensions | Notes |
| --- | --- | --- | --- | --- |
| "Cricket match happening at night under bright stadium lights" | Unsplash | Unsplash License | portrait (1920 x 2560 at 1920 w) | night + bright stadium lights, but not wide/16:9 |
| "A cricket stadium is filled with spectators at night" | Unsplash | Unsplash License | 1920 x 1209 | night, but not 16:9 |
| "Stadium at night time" (Arun Jaitley Stadium, Delhi) | Unsplash | Unsplash License | 1920 x 703 (aspect ≈ 2.73:1) | night + full field/pitch, but no floodlights and not 16:9 |
| "File:Sher-e-Bangla National Cricket Stadium at night.jpg" | Wikimedia Commons | CC BY-SA 4.0 | 3264 x 2448 (1.33:1) | night, but not 16:9 and green pitch not detected |
| "File:Rajiv Gandhi International Cricket Stadium.jpg" | Wikimedia Commons | CC BY 4.0 | 4032 x 3024 (1.33:1) | night match (2025 IPL), green pitch not detected |

## Usage

The file is served from the web app's public assets directory, so it is reachable at
`/assets/cricket-stadium-floodlights.jpg` when the Next.js app is running.

## Responsive derivatives (used by the Cricket Centre hero)

The original JPEG remains the master asset (and its attribution above is
preserved in this documentation only; it is not rendered in the customer UI).

Generated WebP derivatives for responsive serving:

- `apps/web/public/assets/cricket-stadium-floodlights-1920.webp` (1920 px wide, ~134 KB)
- `apps/web/public/assets/cricket-stadium-floodlights-960.webp` (960 px wide, ~41 KB)
- `apps/web/public/assets/cricket-stadium-floodlights-480.webp` (480 px wide, ~12 KB)

The Cricket Centre hero uses a `<picture>` element with `media` sources for
desktop (>= 1024 px) and tablet (>= 640 px), falling back to 480 px. The image
is decorative (`alt=""`, `aria-hidden`) and is never shown in the DOM beyond
the compressed derivative. No attribution text is rendered in the interface.

## Licensed cricket image set (apps/web/public/assets/cricket/)

A deterministic set of 10 cricket images (one original JPEG plus 1920/960/480 px WebP derivatives each) is served from `apps/web/public/assets/cricket/`.
The mapping of source URL, license, author, license URL and generated file names is recorded in `apps/web/public/assets/cricket/image-manifest.json`.

Naming convention: the original of each image is `<base>.jpg`; the WebP derivatives are `<base>-1920.webp`, `<base>-960.webp` and `<base>-480.webp`. The base name of the pre-existing asset (`cricket-stadium-floodlights`) was kept for the Barsapara Cricket Stadium match under floodlights image.

### `cricket-stadium-floodlights`

- **Title:** Barsapara Cricket Stadium match under floodlights
- **Source (file page):** https://commons.wikimedia.org/wiki/File:File:Barsapara_Cricket_Stadium_match_under_floodlights.jpg
- **Source URL (original file):** https://upload.wikimedia.org/wikipedia/commons/8/81/Barsapara_Cricket_Stadium_match_under_floodlights.jpg
- **License:** CC BY-SA 4.0
- **Author:** Javs1233
- **License URL:** https://creativecommons.org/licenses/by-sa/4.0
- **Attribution:** "Barsapara Cricket Stadium match under floodlights" by Javs1233, Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0). Share-alike: derivative works must be licensed under https://creativecommons.org/licenses/by-sa/4.0 or later.
- **Files:** `cricket-stadium-floodlights.jpg` (original), `cricket-stadium-floodlights-1920.webp`, `cricket-stadium-floodlights-960.webp`, `cricket-stadium-floodlights-480.webp`.

### `t20i-cricket-match-between-india-vs-australia-at-mcg-melbourne`

- **Title:** T20I Cricket Match between India vs Australia, at MCG, Melbourne
- **Source (file page):** https://commons.wikimedia.org/wiki/File:File:T20I_Cricket_Match_between_India_vs_Australia,_at_MCG,_Melbourne.jpg
- **Source URL (original file):** https://upload.wikimedia.org/wikipedia/commons/3/30/T20I_Cricket_Match_between_India_vs_Australia%2C_at_MCG%2C_Melbourne.jpg
- **License:** CC BY-SA 4.0
- **Author:** Abhi psy pu
- **License URL:** https://creativecommons.org/licenses/by-sa/4.0
- **Attribution:** "T20I Cricket Match between India vs Australia, at MCG, Melbourne" by Abhi psy pu, Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0). Share-alike: derivative works must be licensed under https://creativecommons.org/licenses/by-sa/4.0 or later.
- **Files:** `t20i-cricket-match-between-india-vs-australia-at-mcg-melbourne.jpg` (original), `t20i-cricket-match-between-india-vs-australia-at-mcg-melbourne-1920.webp`, `t20i-cricket-match-between-india-vs-australia-at-mcg-melbourne-960.webp`, `t20i-cricket-match-between-india-vs-australia-at-mcg-melbourne-480.webp`.

### `eden-gardens-cricket-stadium`

- **Title:** Eden Gardens Cricket Stadium
- **Source (file page):** https://commons.wikimedia.org/wiki/File:File:Eden_Gardens_Cricket_Stadium.jpg
- **Source URL (original file):** https://upload.wikimedia.org/wikipedia/commons/f/f1/Eden_Gardens_Cricket_Stadium.jpg
- **License:** CC BY-SA 4.0
- **Author:** Hemang Rindani
- **License URL:** https://creativecommons.org/licenses/by-sa/4.0
- **Attribution:** "Eden Gardens Cricket Stadium" by Hemang Rindani, Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0). Share-alike: derivative works must be licensed under https://creativecommons.org/licenses/by-sa/4.0 or later.
- **Files:** `eden-gardens-cricket-stadium.jpg` (original), `eden-gardens-cricket-stadium-1920.webp`, `eden-gardens-cricket-stadium-960.webp`, `eden-gardens-cricket-stadium-480.webp`.

### `floodlight-on-the-cricket-pitch-headingley-stadium-21st-august-2020`

- **Title:** Floodlight on the cricket pitch, Headingley Stadium (21st August 2020)
- **Source (file page):** https://commons.wikimedia.org/wiki/File:File:Floodlight_on_the_cricket_pitch,_Headingley_Stadium_(21st_August_2020).jpg
- **Source URL (original file):** https://upload.wikimedia.org/wikipedia/commons/8/83/Floodlight_on_the_cricket_pitch%2C_Headingley_Stadium_%2821st_August_2020%29.jpg
- **License:** CC BY-SA 4.0
- **Author:** Mtaylor848
- **License URL:** https://creativecommons.org/licenses/by-sa/4.0
- **Attribution:** "Floodlight on the cricket pitch, Headingley Stadium (21st August 2020)" by Mtaylor848, Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0). Share-alike: derivative works must be licensed under https://creativecommons.org/licenses/by-sa/4.0 or later.
- **Files:** `floodlight-on-the-cricket-pitch-headingley-stadium-21st-august-2020.jpg` (original), `floodlight-on-the-cricket-pitch-headingley-stadium-21st-august-2020-1920.webp`, `floodlight-on-the-cricket-pitch-headingley-stadium-21st-august-2020-960.webp`, `floodlight-on-the-cricket-pitch-headingley-stadium-21st-august-2020-480.webp`.

### `mirpur-national-cricket-stadium-capture-by-dwc-photowalk-04`

- **Title:** Mirpur National Cricket Stadium capture by DWC photowalk 04
- **Source (file page):** https://commons.wikimedia.org/wiki/File:File:Mirpur_National_Cricket_Stadium_capture_by_DWC_photowalk_04.jpg
- **Source URL (original file):** https://upload.wikimedia.org/wikipedia/commons/9/9b/Mirpur_National_Cricket_Stadium_capture_by_DWC_photowalk_04.jpg
- **License:** CC BY-SA 4.0
- **Author:** DeloarAkram
- **License URL:** https://creativecommons.org/licenses/by-sa/4.0
- **Attribution:** "Mirpur National Cricket Stadium capture by DWC photowalk 04" by DeloarAkram, Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0). Share-alike: derivative works must be licensed under https://creativecommons.org/licenses/by-sa/4.0 or later.
- **Files:** `mirpur-national-cricket-stadium-capture-by-dwc-photowalk-04.jpg` (original), `mirpur-national-cricket-stadium-capture-by-dwc-photowalk-04-1920.webp`, `mirpur-national-cricket-stadium-capture-by-dwc-photowalk-04-960.webp`, `mirpur-national-cricket-stadium-capture-by-dwc-photowalk-04-480.webp`.

### `lords-cricket-ground-london-ank-kumar-01`

- **Title:** Lords Cricket Ground, London (Ank Kumar) 01
- **Source (file page):** https://commons.wikimedia.org/wiki/File:File:Lords_Cricket_Ground,_London_(Ank_Kumar)_01.jpg
- **Source URL (original file):** https://upload.wikimedia.org/wikipedia/commons/2/24/Lords_Cricket_Ground%2C_London_%28Ank_Kumar%29_01.jpg
- **License:** CC BY-SA 4.0
- **Author:** Ank Kumar
- **License URL:** https://creativecommons.org/licenses/by-sa/4.0
- **Attribution:** "Lords Cricket Ground, London (Ank Kumar) 01" by Ank Kumar, Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0). Share-alike: derivative works must be licensed under https://creativecommons.org/licenses/by-sa/4.0 or later.
- **Files:** `lords-cricket-ground-london-ank-kumar-01.jpg` (original), `lords-cricket-ground-london-ank-kumar-01-1920.webp`, `lords-cricket-ground-london-ank-kumar-01-960.webp`, `lords-cricket-ground-london-ank-kumar-01-480.webp`.

### `mcg-grand-final-eve-2020`

- **Title:** MCG Grand Final Eve 2020
- **Source (file page):** https://commons.wikimedia.org/wiki/File:File:MCG_Grand_Final_Eve_2020.jpg
- **Source URL (original file):** https://upload.wikimedia.org/wikipedia/commons/f/f0/MCG_Grand_Final_Eve_2020.jpg
- **License:** CC BY-SA 4.0
- **Author:** Pru.mitchell
- **License URL:** https://creativecommons.org/licenses/by-sa/4.0
- **Attribution:** "MCG Grand Final Eve 2020" by Pru.mitchell, Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0). Share-alike: derivative works must be licensed under https://creativecommons.org/licenses/by-sa/4.0 or later.
- **Files:** `mcg-grand-final-eve-2020.jpg` (original), `mcg-grand-final-eve-2020-1920.webp`, `mcg-grand-final-eve-2020-960.webp`, `mcg-grand-final-eve-2020-480.webp`.

### `sher-e-bangla-national-cricket-stadium-floodlights-9`

- **Title:** Sher-e-Bangla National Cricket Stadium floodlights (9)
- **Source (file page):** https://commons.wikimedia.org/wiki/File:File:Sher-e-Bangla_National_Cricket_Stadium_floodlights_(9).jpg
- **Source URL (original file):** https://upload.wikimedia.org/wikipedia/commons/3/31/Sher-e-Bangla_National_Cricket_Stadium_floodlights_%289%29.jpg
- **License:** CC BY-SA 4.0
- **Author:** Nurunnaby Chowdhury (Hasive)
- **License URL:** https://creativecommons.org/licenses/by-sa/4.0
- **Attribution:** "Sher-e-Bangla National Cricket Stadium floodlights (9)" by Nurunnaby Chowdhury (Hasive), Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0). Share-alike: derivative works must be licensed under https://creativecommons.org/licenses/by-sa/4.0 or later.
- **Files:** `sher-e-bangla-national-cricket-stadium-floodlights-9.jpg` (original), `sher-e-bangla-national-cricket-stadium-floodlights-9-1920.webp`, `sher-e-bangla-national-cricket-stadium-floodlights-9-960.webp`, `sher-e-bangla-national-cricket-stadium-floodlights-9-480.webp`.

### `melbourne-cricket-ground-exterior`

- **Title:** Melbourne Cricket Ground exterior
- **Source (file page):** https://commons.wikimedia.org/wiki/File:File:Melbourne_Cricket_Ground_exterior.jpg
- **Source URL (original file):** https://upload.wikimedia.org/wikipedia/commons/1/17/Melbourne_Cricket_Ground_exterior.jpg
- **License:** CC BY-SA 4.0
- **Author:** Joanna Holman
- **License URL:** https://creativecommons.org/licenses/by-sa/4.0
- **Attribution:** "Melbourne Cricket Ground exterior" by Joanna Holman, Wikimedia Commons, licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0). Share-alike: derivative works must be licensed under https://creativecommons.org/licenses/by-sa/4.0 or later.
- **Files:** `melbourne-cricket-ground-exterior.jpg` (original), `melbourne-cricket-ground-exterior-1920.webp`, `melbourne-cricket-ground-exterior-960.webp`, `melbourne-cricket-ground-exterior-480.webp`.

### `floodlights-kennington-oval`

- **Title:** Floodlights Kennington Oval
- **Source (file page):** https://commons.wikimedia.org/wiki/File:File:Floodlights_Kennington_Oval.JPG
- **Source URL (original file):** https://upload.wikimedia.org/wikipedia/commons/b/be/Floodlights_Kennington_Oval.JPG
- **License:** CC BY-SA 3.0
- **Author:** Janko Hoener
- **License URL:** https://creativecommons.org/licenses/by-sa/3.0
- **Attribution:** "Floodlights Kennington Oval" by Janko Hoener, Wikimedia Commons, licensed under CC BY-SA 3.0 (https://creativecommons.org/licenses/by-sa/3.0). Share-alike: derivative works must be licensed under https://creativecommons.org/licenses/by-sa/3.0 or later.
- **Files:** `floodlights-kennington-oval.jpg` (original), `floodlights-kennington-oval-1920.webp`, `floodlights-kennington-oval-960.webp`, `floodlights-kennington-oval-480.webp`.

