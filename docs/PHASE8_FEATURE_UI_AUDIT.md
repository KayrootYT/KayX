# Phase 8 — Repository-wide Feature-to-UI Audit

## Acceptance contract

A user-facing feature is incomplete until it has a discoverable UI entry point. Configurable behavior must be exposed in Settings. Every action must have a contextually correct button/menu. Long-running work must expose progress, status, cancellation where safe, and a recovery path. Controls must call real implementations; no placeholder switches or decorative actions. Existing routes and behaviors must remain reachable.

Automatic safety/performance policies (bounded caches, worker limits, memory trimming, permission enforcement) are not user preferences and must not receive redundant toggles.

## Scope and method

Audited the repository source tree and cross-checked the main navigation routes, `Tool` destinations, Home, file browser, Storage, Tools, Settings, settings persistence, transfer stores/worker, and the feature repositories. This is a source-level integration audit; physical-device behavior still requires Android 16 validation.

## Feature-to-UI matrix

| Surface | Implemented capability | User-facing entry point / action | Audit status |
|---|---|---|---|
| Home | File categories (images, video, audio, documents, APKs, archives), tags and private space | Home category tiles | Present |
| Home | Bookmarks, quick-access folders, recent files | Home sections; bookmark long-press removes a bookmark | Present |
| Home | QR/barcode scanning and copy-to-clipboard | Home QR scanner action | Present |
| Home | Device storage snapshot, root-directory navigation and saved Home folder | Home storage card and Storage/services section; Set as Home now changes the Home folder shortcut | Home-folder behavior repaired in this phase |
| Home | FTP/network storage, recycle bin | Home Storage/services rows | Present |
| Home | Durable background transfer status | Home → Transfer history | Added in this phase |
| Files | Browse folders, open files, MIME/open-with routing, breadcrumbs | Files tab and file rows | Present |
| Files | Search, indexed results, filters, partial/truncated result feedback | Files search surface | Present |
| Files | Sort, hidden files, list/grid, multi-select, dual-pane and active-pane selection | Browser toolbar, menus and Settings defaults | Present |
| Files | Create folder/file, rename, copy, move, duplicate, batch rename, symlink, archive/extract, APK actions | File browser action/context menus | Present; device regression testing remains |
| Files | Transfer progress and operation control | Browser transfer surface and notification actions | Present; app-wide history added below |
| Files | Undo journal, recycle/restore, bookmarks, tags | Browser toolbar/context actions and Storage/Home destinations | Present |
| Files | SAF tree browsing and persisted grants | Storage access picker and SAF browser | Present; provider/device matrix remains |
| Storage | Device usage, categories, large files, duplicate candidates, old videos, cleanup | Storage tab | Present |
| Storage | Tags, private space, recycle bin and restore/permanent-delete flows | Storage tab | Present |
| Storage | Bounded local + granted-SAF inventory; progress, cancel, checkpoint resume, partial-result warnings | Storage → Storage inventory | Added in PR #130 |
| Storage | Durable transfer queue/history, live progress, pause/resume/cancel, remove terminal records | Storage → Transfer history | Added in this phase |
| Tools | Installed apps, APK inspection/signing, DEX, Smali, ARSC/AXML, signing keys | Tools tab and file Open with… routes | Present |
| Tools | Text editor, Hex editor, archive editing, checksums, image/audio/video/font viewers | File Open with… and archive contextual actions | Present |
| Tools | Terminal, root explorer, Shizuku-backed access | Tools tab; backend selection in Settings | Present; privileged-device verification remains |
| Tools | FTP, explicit FTPS, SFTP, SMB3 and WebDAV | Tools → Network storage | Present; protocol integration/device tests remain |
| Tools | Streaming player | Tools → Streaming player | Present |
| Settings | System/Light/Dark/AMOLED, appearance material selector, design themes, 3D icons | Settings → Appearance | Present; standalone Liquid Glass Studio removed |
| Settings | Content-aware folder icons | Settings → Appearance | Added in this phase |
| Settings | Hidden files, dual-pane defaults, swipe-tab mode, delete confirmation, Recycle Bin policy, operation sounds, default sort | Settings → File manager | Recycle Bin and folder-icon controls were missing and are now exposed |
| Settings | Filename matching and modified-age filter | Settings → File search | Present |
| Settings | Bookmark order and settings export/import | Settings → Bookmarks / Settings backup | Present |
| Settings | Saved Home folder | Settings → Home folder; reset to shared-storage default; set from Files folder menu | Added in this phase |
| Settings | Per-extension Open with defaults | Settings → Default file actions; remove saved defaults, create/change via Files → Open with… | Management UI added in this phase |
| Settings | Editor font, syntax highlighting, backup, soft-wrap, completion, smooth mode | Settings → Text editor | Soft-wrap, completion and smooth-mode controls were missing and are now exposed |
| Settings | Hex bytes per row and image maximum zoom | Settings → Hex editor / Image viewer | Present |
| Settings | JavaScript and HTML tap behavior (Ask/Edit/Preview) | Settings → HTML preview | HTML tap behavior was missing and is now exposed |
| Settings | Storage access, SAF grants, Root/Shizuku state and selected privileged backend | Settings → Storage access / Advanced access | Present |
| Settings | Version, licenses, external links, reset | Settings → About | Present |

## Changes in this consolidated phase

- Added `Tool.TRANSFERS` and routed it through the existing saved tool stack.
- Added Transfer history entry points to Home, Storage and Tools; the same screen is used from each location.
- Added a durable transfer-history screen backed by the existing `TransferOperationStore` and `TransferCommandStore`, not a duplicate queue.
- The screen refreshes from durable operation state and WorkManager progress, displaying item counts, current item, byte progress, status, and recorded bytes.
- Pause/resume/cancel controls persist commands for the existing worker. Resume/cancel first verify that the worker is still active; if it is not, the operation is marked for manual review rather than being replayed unsafely.
- Completed/cancelled/failed history entries can be removed. `NEEDS_REVIEW` records remain visible with explicit inspect-source-and-destination guidance; the UI does not offer a blind retry.
- Exposed existing persisted settings that had no Settings-screen control: content-aware folder icons, Recycle Bin behavior, editor soft-wrap, code completion, smooth editor mode, and HTML-file tap action.
- Removed the standalone Liquid Glass Studio screen and its scene/backdrop generator. Shared Liquid Glass rendering used by app icons and the Light/Dark/Transparent appearance selector remains intact.
- Removed the Studio-only custom scene picker, preview controls, shader tuning screen and its generated scene resources; no file-operation, storage or theme-rendering routes depend on that screen.
- No new backend toggle was added for automatic cache limits, thumbnail memory trimming, scan caps, or worker safety limits.

## Safety and regression constraints

- Do not automatically retry uncertain copy/move operations. SAF providers may have committed a destination before interruption.
- Never discard active or `NEEDS_REVIEW` transfer records to make history space.
- Recycle Bin off means permanent deletion only through the existing confirmation/action flow.
- Keep settings backup limited to supported preference keys; never include file paths, SAF grants, credentials, private-space records, or transfer journals.
- Keep old `Tool` routes and saved tool-stack restoration intact when adding a destination.

## Remaining gates (not claimed complete)

1. CI compile, JVM tests, Android instrumentation, release APK verification and security scan for this branch.
2. Physical Android 16 checks for transfer progress/control, process death/manual review, SAF permissions, cancellation, TalkBack, large fonts and reduced motion.
3. Verify FTP/FTPS/SFTP/SMB3/WebDAV against real test servers, including resumable uploads (not yet implemented).
4. Verify root/Shizuku permissions on supported devices and confirm fallback to normal/SAF access.
5. Profile search, inventory scans, thumbnail decoding and file operations on the target phone.
6. Review all screen-level controls on device for touch targets, state feedback and navigation regressions.

## Definition of done

Phase 8 is complete only when the source audit matrix is implemented, branch CI is green, no visible control is inert, existing navigation/regression checks pass, and the device-validation checklist is recorded. A successful CI run alone does not certify physical-device behavior.
