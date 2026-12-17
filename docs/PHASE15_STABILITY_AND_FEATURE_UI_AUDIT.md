# Phase 1–2: Stability and Feature-to-UI Audit

This document is the working acceptance matrix for KayX. It is evidence-based:
- **Implemented** means a source-level entry point or implementation was found.
- **Partial** means a foundation exists but important behavior, safety, or UX is missing.
- **Missing UI** means a capability is not discoverable from an appropriate screen or setting.
- **Needs device test** means source inspection cannot establish real-device correctness.
- **Blocked** means a required backend, permission, platform capability, or safe implementation is not present.

This is not a claim that every tracked source file has been reviewed line-by-line or that Android 16 device tests have passed.

## Phase 1 — Stability gates

| Area | Current evidence | Status | Acceptance work |
|---|---|---|---|
| Build and unit tests | Latest merged Settings parity commit has successful Build and Security workflows | CI verified | Keep CI green for every subsequent change |
| Transfer journal | Durable operation and item states; interrupted RUNNING/PAUSED/CANCEL_REQUESTED become NEEDS_REVIEW | Implemented foundation | Add regression tests for cancel, process death, partial destination, storage-full and provider failures |
| Explicit transfer cancel | Worker clears recovery marker when persisted command is CANCEL | Implemented foundation | Verify marker clearing and UI/history refresh after WorkManager stop races |
| Transfer UI | Bottom progress panel and animated file-action courier exist | Partial | Verify robot stays visible for full active transfer; completed card auto-hides after 5s; remove duplicate top progress; verify dual-pane controls |
| File-list refresh | File Browser view model owns operation flows | Partial | Verify refresh after copy/move/paste/delete/rename/archive/extract in both panes and after SAF operations |
| Storage scanner | MediaStore and Kotlin fallback cap; duplicate candidate/hash budgets; native result parsing now caps retained Kotlin results | Partial | Native JNI/Rust side must enforce cap before allocating/returning complete list; stress test 50k+ and deep trees |
| Offline inventory | Entry/depth limits, cancellation checks, checkpoint/resume and SAF traversal | Implemented foundation | Stress-test checkpoint size, duplicate paths, inaccessible roots, cancellation and removable storage |
| SAF capability safety | Several operations are unsupported for SAF in the ViewModel | Partial | Show capability-aware disabled actions/reasons; implement supported operations; never silently fall back to unsafe path operations |
| Thumbnail/media memory | Thumbnail and preview components exist | Partial | Verify bounded LRU/disk cache, lifecycle disposal, sampled large-image decode and video preview release |
| Cloud Drive | Encrypted AndroidKeyStore token vault, manual account connection, list/quota/upload/download | Partial | Refresh/expiry UX, least-privilege scopes, pagination without unbounded accumulation, byte progress/cancel, export Workspace files |
| Wi-Fi Share | QR token, same-LAN server, receive progress, transfer history | Partial / security review | HTTP currently exposes file bytes and bearer token to local network; add pairing confirmation, short-lived one-time tokens, checksum, trusted-network warning and TLS/fingerprint design |
| Permissions | Broad storage/package/install permissions are declared | Partial | Document purpose, request only when feature is used, handle denial/revocation and review policy compatibility |
| Accessibility | Compose content descriptions and some touch semantics exist | Needs device test | TalkBack traversal, 200% font scaling, contrast, reduced motion and minimum touch targets |
| Android 16 | CI build does not equal physical-device validation | Needs device test | Run on physical Android 16 phone, low-storage, background/foreground, removable storage and large-file scenarios |

### Phase 1 regression checklist

- [ ] Cancel an active copy and confirm it becomes CANCELLED, not NEEDS_REVIEW.
- [ ] Reopen app after explicit cancellation; no stale interrupted-transfer warning.
- [ ] Kill process during active transfer; operation becomes NEEDS_REVIEW and is never auto-replayed.
- [ ] Cancel during a WorkManager stop race; no stale worker or recovery marker remains.
- [ ] Fill destination storage mid-copy; partial file is handled and status is accurate.
- [ ] Copy/move across internal storage and SAF; verify destination and source state.
- [ ] Refresh both panes after every mutating operation.
- [ ] Scan a directory tree beyond 50,000 files; UI remains responsive and reports truncation.
- [ ] Cancel storage scan during traversal and duplicate hashing.
- [ ] Open very large images/videos repeatedly; memory returns to a stable baseline.
- [ ] Disconnect/revoke Google Drive; show a recoverable reconnect state.
- [ ] Receive a corrupted/truncated Wi-Fi transfer; reject it and remove temporary .part file.

## Phase 2 — Feature-to-UI mapping

| Feature group | Primary UI entry | Settings / discoverability | Current assessment |
|---|---|---|---|
| Home dashboard | Home tab | Home folder and bookmarks settings | Partial — audit widget customization and quick-access completeness |
| Recent files / activity | Home and transfer history | Clear/history behavior | Partial — verify filtering, empty state and refresh |
| Quick Access | Home tab | Bookmark ordering and home folder | Partial — verify WhatsApp, Downloader, Recorder, Screenshot and permission-aware fallbacks |
| File browsing | Files tab | Hidden files, default sort, dual pane, dual tabs | Implemented foundation |
| File search | Search screen / Files | Search mode and modified-age filter | Implemented foundation; cancellation/memory tests required |
| File actions | File row/context menu | Confirm delete, Recycle Bin, operation sounds | Partial — verify every action has valid capability and progress |
| Copy / move / paste | Files toolbar/context menu | Conflict policy and defaults where available | Partial — end-to-end refresh and cancel tests required |
| Recycle Bin | Files / Tools entry | Use Recycle Bin toggle | Implemented foundation; restore/permanent-delete tests required |
| Bookmarks | Home and Files | Bookmark ordering | Implemented |
| Home folder | Home / Files | Home folder setting | Implemented |
| Archive | Files context menu / Tools | Archive preferences where configurable | Partial — SAF capability parity and interrupted extraction |
| APK manager | Tools | Install permission guidance | Partial — install/inspect/share behavior and permission denial tests |
| Storage dashboard | Storage tab | Storage access and scan options | Implemented foundation; real-device inventory verification |
| Space Cleanup | Storage tab | Cleanup confirmation / safe exclusions | Partial — ensure every suggested deletion is previewed and reversible |
| Duplicate finder | Storage / Cleanup | Scan limits and cancellation | Partial — sample limits and false-positive handling |
| Large / old files | Storage / Cleanup | Age/size filters | Implemented foundation; sorting and refresh tests |
| SD card / SAF | Storage access and Files picker | Persisted tree grants | Partial — provider capability matrix and revoked-grant UX |
| Google Drive | Storage / Cloud | Account connect/disconnect | Partial — no auto-reconnect; token expiry, pagination, progress and export |
| Wi-Fi Share | Tools / Share | Same Wi-Fi/hotspot guidance | Partial — security hardening and send/receive lifecycle |
| Transfer history | Tools / Wi-Fi Share history | Retention and clear controls | Partial — validate every history action and stale paths |
| Text editor | Open With / Tools | Font size, wrap, backup | Implemented foundation |
| Hex editor | Open With / Tools | Bytes per row | Implemented foundation |
| Image viewer | Open With / Tools | Maximum zoom | Implemented foundation |
| HTML preview | Open With / Tools | JavaScript and tap behavior | Implemented foundation; keep local-only/network boundary clear |
| Network storage | Tools / Storage | Connection management | Partial / verify discoverability and credentials lifecycle |
| Root / Shizuku | Settings > Advanced access | Access backend selector | Implemented foundation; permission and unsupported-device tests |
| Settings backup | Settings | Export/import | Implemented foundation; round-trip and malformed backup tests |
| Diagnostics / maintenance | Settings > Maintenance | Cache/reset controls | Partial — verify each control is safe and reports outcome |
| Themes / visual options | Settings > Appearance | Theme, glass, accent, background, 3D icons | Partial — simplify duplicate choices and ensure four requested appearance modes |
| Accessibility | System behavior across all tabs | Reduced motion and accessibility preferences | Missing/partial — complete app-wide audit |

## UI completion rules

1. Every user-facing feature must have a discoverable screen, menu item, or action.
2. Every configurable behavior must have one authoritative Settings control; avoid duplicate controls.
3. Every background operation must expose progress, current action, result, and cancellation where safe.
4. Unsupported operations must explain why and offer a valid alternative; never show a dead button.
5. Every screen needs loading, empty, error, and success states where applicable.
6. Destructive actions need confirmation, preview, undo/recovery where feasible, and an accurate final result.
7. Preserve existing navigation and user data when redesigning.

## Current implementation change in this phase

StorageScanner.walkNative() now bounds the Kotlin-side result list to MAX_SCAN_FILES, checks interruption while parsing, and reports truncation. This does not yet prove the native Rust/JNI scanner is bounded before it creates the returned list; that remains an explicit follow-up rather than being marked complete.

## Verification update — 2026-12-18

### Phase 18 corrections
- The Phase 18 Google Drive and Storage Inventory changes are merged on `main`.
- Final Phase 18 PR-head Build and Test + Security Scan passed, and both workflows also passed on the merge commit's `main` push.
- The earlier Phase 18 wording above that described CI as still pending is superseded by the verification update in `AUDIT_STATUS.md`; Android 16 and provider testing remain open.

### Phase 19 — courier progress behavior
- Fixed the courier's animated horizontal position so it is driven by its animation phase while the operation is active, not by the transfer percentage.
- The runway fill and numeric percentage continue to represent actual transfer progress.
- Completion moves the courier to the destination. The existing five-second completion-card dismissal remains unchanged.
- Added JVM tests for active courier position clamping and completed destination positioning.
- The WebGL scene is not verified: `FileActionScene3D.kt` references `three.min.js`, but that runtime is absent from the packaged asset tree. The Canvas courier is the current fallback; do not describe the WebGL scene as working until the runtime is bundled and tested.
- Android 16 visual testing is still required to confirm the robot remains visible throughout real long-running operations.
