# Phase 7 — device, accessibility and release validation

This checklist is a release gate, not a claim that a physical handset has already been tested.
CI builds APKs, compiles instrumentation tests, checks the release signature, target SDK,
zip alignment, native libraries, manifest permissions, and preserves dependency license
metadata. Physical runtime checks must be performed on the target Android 16 handset.

## Automated checks (CI)

- Kotlin unit tests and Rust unit tests pass.
- Android instrumentation test APK compiles.
- Release APK signature verifies and is zip-aligned.
- Target SDK is 36 and expected native libraries are present.
- Every merged manifest permission is present in `docs/APK_PERMISSION_ALLOWLIST.txt`.
- Release runtime dependency graph is archived and third-party LICENSE/NOTICE resources
  are retained in the APK alongside `THIRD_PARTY_NOTICES.md`.

## Android 16 physical-device matrix

Run on the target phone, with battery saver both off and on where applicable:

1. Search: scan a wide directory, a deep tree, hidden files, and a directory containing
   unreadable entries. Change the query rapidly and cancel/back out; confirm the UI remains
   responsive, no stale query results appear, and a partial result is marked as truncated.
2. Inventory: scan shared storage and a SAF tree containing many empty directories; cancel
   during local traversal and during SAF traversal; resume the local scan; confirm memory
   remains bounded and the result never claims completeness after a queue cap.
3. Thumbnails: scroll quickly through mixed 4K photos, long videos, PDFs, APKs and audio
   covers; rotate the screen; background/foreground the app; confirm no OOM, ANR, or stuck
   loading rows. Trigger Android memory pressure and confirm previews are evicted/reloaded.
4. File operations: copy, move, rename, delete/undo and SAF transfers for small files, large
   files and nested folders. Interrupt a transfer, relaunch, inspect recovery state, and
   verify source/destination contents and checksums.
5. Accessibility: enable TalkBack and navigate Home, Storage, Tools, Settings, search results,
   file rows, selection controls and transfer actions. Confirm each actionable element has a
   meaningful label, state and role; focus order follows visual order; no action depends only
   on color or gesture.
6. Font scaling: test Android display/font size at default, 1.3× and largest supported size.
   Confirm labels wrap/scroll without clipping and dialogs/actions remain reachable.
7. Reduced motion: enable Android Accessibility > Remove animations (or set animator duration
   scale to 0 in Developer options). Confirm Compose transitions finish immediately, with no
   essential state communicated only through animation.
8. Performance: record cold launch, warm launch, directory open, search, thumbnail scroll and
   1 GB file copy. Check memory in Android Studio/Perfetto or `dumpsys meminfo`, frame jank,
   battery/thermal behavior, and transfer throughput. Repeat after a sustained 10-minute browse.

## Acceptance criteria

- No crash, ANR, OOM, duplicate/missing file, or incorrect recovery state.
- Search/inventory caps report truncation instead of presenting partial data as complete.
- Thumbnail cache stays within its configured byte budget and concurrent decodes stay capped.
- TalkBack can complete core file operations without sighted assistance.
- Large font and reduced-motion settings preserve all functionality.
- Attach device model, Android build, test date, memory snapshots and operation checksums to
  the release record before declaring physical-device validation complete.
