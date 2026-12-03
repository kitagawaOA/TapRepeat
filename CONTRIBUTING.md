# Contributing to TapRepeat

Thank you for helping improve TapRepeat.

## Development setup

Install the toolchain listed under [Build from source](README.md#build-from-source), open the repository root in Android Studio, and run the same checks as continuous integration before submitting a change:

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

## Guidelines

- Keep implementation code, comments, commit messages, and documentation in English.
- Keep user-facing text in Android string resources; add Japanese translations under `values-ja`.
- Preserve offline-only behavior. Do not add advertising, analytics, telemetry, or network access.
- Do not expand the Accessibility Service beyond dispatching user-configured gestures without a documented design and privacy review.
- Keep settings validation covered by local unit tests.
- Never commit signing keys, passwords, local SDK paths, generated APKs, or build output.

## Pull requests

Explain the user-visible change, describe how it was tested, and include screenshots when the interface changes. Keep each pull request focused on one coherent change.
