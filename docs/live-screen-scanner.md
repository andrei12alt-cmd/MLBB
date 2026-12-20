# MeiHub live screen scanner

## Current implementation

- The app exposes separate Draft Scan and Live HUD Scanner entry points. The explicit `scan_mode` extra routes MediaProjection frames to the intended pipeline; the live HUD path no longer depends on an empty hero list.
- The HUD processor takes ownership of the captured bitmap until its asynchronous work completes, avoiding a second full-screen bitmap copy. Capture teardown stops MediaProjection and releases the virtual display and ImageReader.
- HUD regions have independent cadence targets: minimap 500 ms, match timer 1,000 ms, KDA/gold 2,000 ms.
- Region crops use normalized coordinates and sampled-pixel fingerprints to skip OCR when the crop is unchanged.
- ML Kit OCR parses timer, KDA, and gold text. The game-state engine rejects backwards timer/KDA values and implausible gold jumps while retaining the last accepted value.
- Draft hero-name OCR remains on its existing full-frame path.

## Calibration and known gaps

The initial landscape HUD crop rectangles are starting estimates, not device-calibrated coordinates. They must be checked against real MLBB screenshots and adjusted for HUD layout, safe areas, and aspect ratio.

The minimap crop is currently fingerprinted and surfaced to a callback. Enemy-dot detection, stable enemy identity/last-seen tracking from pixels, objective recognition, and coach recommendations are not yet connected. OCR values also need on-device validation against actual MLBB HUD text.

## Verification

Unit tests cover scan cadence, unchanged-region gating, backwards-reading rejection, enemy sighting storage, and basic timer/KDA/gold parsing. The GitHub Actions workflow runs unit tests before building the debug APK.
