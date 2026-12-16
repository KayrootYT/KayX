# Phase 13 — Space Cleanup redesign and reliability

## UI changes
- Rebuilt Space Cleanup as a responsive Liquid Glass surface with a recovery summary, device storage meter, recommended cleanup actions, app/messaging actions, and a two-column category browser.
- Added lightweight spring-based press feedback with a subtle 3D tilt to category tiles; no real-time shader or expensive blur dependency was introduced.
- Added category counts and sizes for Images, Videos, Audio, Documents, APKs, Archives, and Large files.
- Kept one Duplicate Review entry point. It opens the existing duplicate candidate list rather than creating another duplicate-cleanup tile.
- Kept deletion behind an explicit confirmation. The dialog cannot be dismissed while deletion is active; controls are disabled until the operation completes.
- After deletion, the confirmation closes and the UI reports the actual byte count returned by the deletion operation.

## Accuracy and performance
- Unused-app APK size is no longer included in the reclaimable-space estimate; APK size does not guarantee the amount Android will reclaim after uninstalling app data.
- Device storage statistics are read on Dispatchers.IO.
- Duplicate fallback hashing and byte-for-byte comparison now check interruption and propagate cancellation instead of swallowing InterruptedException as a normal hash mismatch.
- Existing shared-storage canonical-path and symlink deletion guards remain unchanged.

## Validation
- Added a JVM test asserting that duplicate byte comparison propagates cancellation.
- CI build, unit tests, APK packaging, and device validation must be checked after this branch's pull request run. No physical Android 16 device result is claimed by this document.
