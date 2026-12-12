# Phase 10 — Launcher identity and remaining release hardening

## Current baseline

- Base commit: `a8c2393d3d274ee327434ef1fe1d4ab52cab0d9f`.
- Phase 8 feature-to-UI source audit: `docs/PHASE8_FEATURE_UI_AUDIT.md`.
- Phase 9 end-to-end regression baseline: `docs/PHASE9_END_TO_END_AUDIT.md`.
- Android 16 device checklist: `docs/PHASE7_DEVICE_VALIDATION.md`.
- User-provided crystal-glass KayX artwork replaces the old flat folder launcher glyph in this phase. The manifest continues to reference `@drawable/ic_launcher`; only the resource implementation changes.

## Consolidated remaining implementation and verification

| Priority | Area | Remaining work | Completion evidence |
|---|---|---|---|
| P0 | Android 16 device regression | Exercise SAF grants/revocation/read-only providers; transfer interruption and NEEDS_REVIEW recovery; Shizuku grant/revocation and fallback | Device, OS build, test date, logs and pass/fail record |
| P0 | Accessibility | TalkBack core flows, 1.3x/largest font scale, reduced motion, contrast and focus order | Completed device matrix; no clipped or unlabeled actions |
| P1 | Network storage | Disposable-server integration tests for FTPS, SFTP, SMB3 and WebDAV; protocol-safe resumable uploads only after remote offset/validator verification | Server-backed tests per protocol; unsafe resume rejected |
| P1 | Archive/APK/editor/media | Verify RAR/7z/TAR, malformed and encrypted ZIP, traversal/limits; split APK install; editor autosave/large files; codec/unsupported-format behavior | Focused JVM/instrumentation tests and sample-file matrix |
| P1 | Performance | Profile wide/deep directories, search cancellation, storage inventory, thumbnail decode/cache, sustained large transfers | Memory/latency/jank measurements on Android 16 handset |
| P2 | UI consistency | Finish shared Liquid Glass treatment across remaining file-browser toolbars/rows, Storage detail surfaces, dialogs and Settings | Screenshot review across Light/Dark/AMOLED; touch-target and reduced-motion checks |
| P2 | Release | Verify signed release APK, permissions allowlist, dependency notices, zip alignment and native ABIs | CI artifact inspection plus install/update test on handset |

## Safety and scope

- Do not claim device behavior from CI.
- Do not automatically replay uncertain transfers or add resumable upload without protocol-specific validation.
- Keep Google Drive optional; local file management must remain usable offline and without login.
- Keep the app free/offline-first: no subscription, ads, analytics or remote entitlement checks.
- Every user-facing feature must have a discoverable action; configurable behavior belongs in Settings.

## Phase 10 acceptance

Launcher resource compiles and is packaged on the final PR head; Build and Test plus Security Scan pass; no manifest/package identity change; remaining device-only checks stay explicitly open until recorded on the target Android 16 handset.
