# Phase 8 — Feature-to-UI audit

## Goal

Every implemented user-facing capability must have a discoverable, usable entry point and meaningful state feedback. Backend-only safety/performance work remains automatic and must not create redundant settings.

## Audit matrix (main at Phase 8 start)

| Area | Existing implementation | UI entry point / status |
|---|---|---|
| File browsing, multi-select, copy/move, rename, delete, recycle bin | File browser + filesystem repositories | Files tab and contextual actions — present |
| Durable transfer execution | WorkManager worker, durable operation/command stores, checkpoints, notification actions | Browser transfer progress exposes Pause/Resume/Cancel and retry/recovery feedback — present; app-wide transfer history is still a follow-up |
| Search index, filters, truncation | Indexed search engine and bounded cache | Files search surface with filters and partial-result feedback — present |
| Storage cleanup, large files, duplicates, old videos | StorageScanner and cleanup flows | Storage tab — present |
| Bounded offline inventory over local + persisted SAF trees | OfflineStorageInventory, cancellation, local checkpoint/resume, explicit truncation | Missing at audit start; added Storage → Storage inventory screen in Phase 8 |
| Thumbnail cache and memory-pressure trimming | Shared bounded thumbnail cache and Activity trim callback | Automatic behavior; no user setting is required |
| Tags, private space, recycle bin | Existing stores and screens | Storage tab — present |
| App/APK, signing, Smali, terminal, root/Shizuku, network storage, streaming | Existing feature screens | Tools tab — present |
| FTP, explicit FTPS, SFTP, SMB3, WebDAV | Protocol clients and unified network-storage screen | One Tools tile; protocol summary was incomplete and is now corrected |
| Appearance, file-manager defaults, search defaults, editor, storage grants, advanced access, settings backup | SettingsStore and SettingsScreen | Settings tab — present |
| APK target SDK, permissions, signing, dependency/license audit | CI/release verification | Release engineering, not an end-user UI feature |

## Phase 8 implementation

- Added Tool.INVENTORY and routed it through the existing app tool stack.
- Added a Storage tab entry for Storage inventory.
- Added a read-only inventory screen that runs the bounded local + granted SAF inventory, shows discovered-entry progress, supports cancellation, offers checkpoint resume, displays scan truncation/inaccessible-root warnings, and lists the largest files.
- Added an opt-in duplicate-group calculation switch; it is off by default because hashing adds work.
- Updated the Network Storage tile description to name FTP, FTPS, SFTP, SMB3 and WebDAV.

## UI integration rules

- Do not expose a toggle for an automatic optimization (cache bounds, worker caps, memory trimming).
- Do expose explicit user actions (scan, refresh, pause, resume, cancel, retry, restore) at the screen where users need them.
- Every long-running operation must communicate progress, cancellation state, partial results, and recovery requirements.
- Do not expose unsupported or unimplemented operations as active controls.
- Keep destructive cleanup behind existing confirmation flows.

## Remaining verification

- CI must compile the new screen and run the existing Rust/Kotlin/instrumentation/release checks.
- Confirm TalkBack labels, large-font layout, cancellation/resume and SAF behavior on the Android 16 handset.
- App-wide transfer history/control surface remains a separate UI gap; current Pause/Resume/Cancel is available while the browser transfer is active.
