# Changelog

All notable changes to TapRepeat are documented in this file. The project follows [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Fixed

- "Stop now", closing the floating panel, and accessibility interruptions no longer replace the last result (for example "Tap count completed") when nothing is running
- The floating panel no longer becomes slightly more transparent after each drag
- The highlighted quick preset now follows manually edited values, and tapping the selected preset no longer deselects it

## [1.0.0] - 2026-07-18

### Added

- One-position tap automation powered by Android's Accessibility Service gesture API
- Inclusive randomized timing range and finite or unlimited tap counts
- Draggable, edge-snapping overlay controls and draggable tap target
- Always-available stop controls, run-time limits, countdown, and screen-off safety stop
- Presets, target locking, haptic feedback, and persisted settings
- English and Japanese in-app localization
- Offline-only operation with no advertising, analytics, or network permission
