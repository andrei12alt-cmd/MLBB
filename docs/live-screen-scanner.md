# MeiHub live screen scanner

## Current implementation

- The app exposes separate Draft Scan and Live HUD Scanner entry points. The explicit `scan_mode` extra routes MediaProjection frames to the intended pipeline; the live HUD path no longer depends on an empty hero list.
- The HUD processor takes ownership of the captured bitmap until its asynchronous work completes, avoiding a second full-screen bitmap copy. Capture teardown stops MediaProjection and releases the virtual display and ImageReader.
- HUD regions have independent cadence targets: minimap 500 ms, match timer 1,000 ms, KDA/gold 2,000 ms.
- Region crops use normalized coordinates and sampled-pixel fingerprints to skip OCR when the crop is unchanged.
- ML Kit OCR parses timer, KDA, and gold text. The game-state engine rejects backwards timer/KDA values and implausible gold jumps while retaining the last accepted value.
- Draft hero-name OCR remains on the full-frame path, but candidates are accepted only while a ban/pick marker indicates the pick phase. The detector requires an exact hero name in a team-slot region, ignores bans and unknown phases, clears candidates when they disappear, and requires a stable observation before assigning a slot.
- The floating suggestions panel displays scanner status as well as draft recommendations. Subsequent panel updates use an in-process broadcast so they do not repeatedly start a background service.
- Android 13+ notification permission is requested before capture consent; declining notifications does not block the user-authorized scan. MediaProjection startup errors are reported in the app status.

## Calibration and known gaps

The initial landscape HUD crop rectangles are starting estimates, not device-calibrated coordinates. They must be checked against real MLBB screenshots and adjusted for HUD layout, safe areas, and aspect ratio.

Draft phase text and pick-slot coordinates also need validation against current MLBB draft screens. A phase label that OCR cannot read will intentionally prevent automatic pick registration. The red-pixel minimap detector and stable enemy identity/last-seen tracking are heuristic and can mistake pings or effects for enemies. OCR values and capture lifecycle need on-device validation; no real-device validation is claimed.

## Verification

Unit tests cover scan cadence, unchanged-region gating, backwards-reading rejection, enemy sighting storage, and basic timer/KDA/gold parsing. The GitHub Actions workflow runs unit tests before building the debug APK.
