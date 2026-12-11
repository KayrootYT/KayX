# Phase 9 — End-to-End Functional & Regression Audit

## Acceptance contract

This phase validates behavior, not just source presence or screen visibility. A feature is accepted only when its UI action reaches the intended implementation, state survives the required lifecycle, failures are visible, and existing navigation remains intact. No physical-device result is inferred from CI.

## Audited repository baseline

Baseline: `main` at `0a8803367ceb1bb628b895df5539bda8ba0d2ce7` (2026-12-11).

The current main CI evidence at this baseline:
- Build and test workflow: success (run 48782523546).
- Security scan: success (run 48782523388).
- The build workflow compiles the Android instrumentation APK and verifies debug/release APKs, release signature, target SDK, zip alignment, native library presence, permission allowlist, and license metadata.
- Instrumentation tests are compiled by CI; the workflow explicitly does not provision a virtual Android device and therefore does not execute the UI tests on a real device.

## End-to-end regression matrix

| Area | Entry points and actions to exercise | Required observable result | Current evidence / remaining gate |
|---|---|---|---|
| Home | Category tiles, Quick Access, Recent, bookmarks, QR scanner, Home folder, storage/service shortcuts | Correct destination opens; empty/error states are explained; Set as Home persists across restart | Source wiring and unit coverage exist; physical navigation/lifecycle test pending |
| Files | Browse, breadcrumbs, search/filter, sorting, hidden files, list/grid, dual pane, selection, Open with, create/rename/copy/move/delete, undo, archive, share, properties, bookmarks, tags | Correct active pane/path; no stale results; item outcomes and partial failures are visible; existing routes preserved | JVM repository/state tests and CI pass; SAF provider and large-folder device matrix pending |
| Storage | Usage dashboard, categories, cleanup, duplicates, tags, private space, recycle bin, SAF browser, Storage Inventory, Transfer History | Scan progress/cancel/resume; deletion confirmation and recovery; durable transfer status; no blind retry after uncertain completion | Inventory and transfer persistence tests exist; Android process-death and provider tests pending |
| Tools | Apps/APK, archive, checksum, text/hex editor, media/font viewers, terminal/root, network storage, streaming, transfer history | Each action opens its real tool; unsupported formats/protocols fail clearly; long tasks expose status and safe cancellation | Repository tests and security checks exist; real sample/device/server coverage incomplete |
| Settings | Appearance/theme, icons, file manager defaults, search, bookmarks, Home folder, Open with defaults, editor/HTML/hex/image settings, storage access, backup/import, advanced access, licenses | Every control persists, affects the named feature, survives restart/restore, and rejects invalid backup values | Settings backup and store source are present; full control-by-control device verification pending |
| Navigation/lifecycle | Bottom tabs, nested tool stack, Back, rotation, process recreation, external file intent, private-space lock, SAF grants | No lost/incorrect route; no private path persisted; revoked permissions are handled without crash | Source-level wiring and startup instrumentation test exist; Android 16 device run pending |
| Accessibility/performance | TalkBack, font scale, reduced motion, large lists, thumbnails, memory pressure, background/foreground | Named controls, logical focus, no clipped actions, bounded memory, responsive cancellation | Existing bounded-work tests and source safeguards; handset measurements pending |

## Confirmed implementation boundaries

- RAR extraction is implemented through Junrar in `MultiExtract`; older source-audit notes that imply RAR extraction is absent are historical and must not be treated as current status.
- ZIP extraction has explicit limits and path traversal checks. Encrypted ZIP support remains a separate unsupported workflow and must show a clear user-facing error.
- Network storage currently exposes FTP, explicit FTPS, SFTP, SMB3, and WebDAV. Resumable download support exists; protocol-safe resumable uploads are not implemented.
- SAF browsing is a dedicated Storage route backed by persisted tree grants. It is not interchangeable with the normal `java.io.File` browser; test read-only providers, revoked grants, removable volumes, and cross-tree operations separately.
- Transfer History uses the durable operation/command stores and WorkManager. Interrupted/uncertain operations are marked for review rather than automatically replayed.
- Root/Shizuku workflows require real permission lifecycle tests. Dhizuku is not implemented and must not be presented as an available capability.
- CI success proves the configured build/test/security workflow passed. It does not prove runtime behavior on the user's Android 16 device.

## Consolidated remaining work

1. Add regression coverage for every transfer-history transition: queued, running, pause requested, paused, resume requested, cancel requested, terminal state, and process interruption. Verify the UI never offers unsafe replay for `NEEDS_REVIEW`.
2. Exercise SAF permission persistence, read-only grants, revoked grants, import/export, cross-tree copy/move, cancellation, and source-cleanup failure against Android's document providers.
3. Add disposable-server integration coverage for FTPS, SFTP, SMB3, and WebDAV; implement resumable uploads only with protocol-specific verified offsets/validators.
4. Verify archive UX for RAR, 7z, TAR variants, malformed archives, encrypted ZIPs, duplicate paths, traversal attempts, and extraction-limit failures.
5. Verify Root/Shizuku grant and revocation lifecycle, denied-permission fallback, and command cancellation on supported hardware.
6. Verify settings persistence and effect mapping for every visible switch/segmented control/stepper, including export-import round trips and reset.
7. Run the Android 16 handset matrix in `docs/PHASE7_DEVICE_VALIDATION.md`, record model/build/date/results, and fix any reproduced regressions.
8. Profile large directories, search cancellation, storage inventory, thumbnail decoding, and sustained transfers on the target phone.

## Definition of done

Phase 9 is complete only when all automated checks pass, the relevant regression tests are added, every user-facing control is proven functional, no existing route regresses, and the Android 16 device checklist is recorded. Until device results are attached, physical-device validation remains OPEN.

## Duplicate-option cleanup completed in this phase

Source inspection found two duplicate cleanup entry points inside the same Space cleanup screen:
- `Duplicate files` appeared in both the Recommended to clean up list and the File cleanup tile grid. The duplicate tile was removed; the single recommended action remains, retaining SHA-256 review and explicit Recycle Bin confirmation behavior.
- The Apps section title and its `App cleanup` row repeated the same label. The section is now `Apps` and the unique navigation action is named `Manage installed apps`.

The destructive cleanup action previously ran in a coroutine without an in-progress state. It now shows an indeterminate progress bar and `Deleting selected files…`, disables repeat confirmation/cancel while deletion is active, reports errors through the snackbar, and restores controls in a `finally` block. No fake percentage or unsupported cancellation action is exposed.

These changes preserve the single underlying duplicate-cleanup workflow and existing app-manager route; they remove only redundant presentation, not functionality.

## Cloud storage integration (initial provider bridge)

- Added a native Cloud Storage screen reachable from Tools and Settings.
- Uses Android's Storage Access Framework document-tree picker; supported installed document providers can expose Google Drive, Dropbox, OneDrive, Nextcloud, and other accounts without KayX collecting provider passwords.
- Persisted tree permissions are listed with provider label and read/write status; opening a location reuses the SAF browser, and disconnect revokes only KayX's persisted grant (it does not delete cloud files).
- Provider availability and write capabilities depend on the installed provider app and Android document-provider implementation. Direct provider-specific OAuth APIs, continuous background sync, and provider-independent guarantees are not claimed.
- Required device verification: connect/revoke/reconnect, offline provider, read-only provider, upload/download/rename/move/delete, large-file interruption, and process recreation on Android 16.
