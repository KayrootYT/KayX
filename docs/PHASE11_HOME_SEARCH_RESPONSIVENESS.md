# Phase 11 — Home and Search responsiveness

## Scope

- Keep the existing native Home dashboard and its navigation/feature routes intact.
- Move the Home Organise / Tags live-file count off the Compose UI thread.
- Recompute that count when the observable tag snapshot changes.
- Move Recently opened file existence/type checks off the Search screen composition path.
- Preserve recent-file opening behavior, including folder navigation and file Open-with routing.

## Implementation notes

- Home captures the current `TagStore.tags` snapshot on the UI thread, then checks distinct paths on `Dispatchers.IO`.
- Search uses a keyed `produceState` snapshot for recent-file existence and directory type. A not-yet-checked entry displays a neutral “Checking file…” label and cannot be opened until metadata is ready.
- No storage paths, permissions, search scope, file operations, or persisted settings are changed.

## Verification gates

- CI Android build, unit tests, instrumentation-test compilation, APK artifact verification, and source security scan.
- On-device Android 16 checks remain required for Home scrolling, Search recent items, accessibility, and large-storage responsiveness.
