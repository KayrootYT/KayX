# KayX — One-phase premium app-wide UI redesign

## Objective

Deliver one consolidated, native Kotlin + Jetpack Compose redesign across the existing KayX application. This is not a separate demo, preview route, web rewrite, or feature-removal exercise. Existing destinations, file actions, permissions, repositories, persisted settings, and offline-first behavior must remain intact.

## Product and interaction contract

- Every user-facing feature must have a discoverable UI entry point.
- Every configurable behavior must have a real Settings control and persisted effect.
- Every action must use the correct contextual button/menu and show its outcome.
- Long-running work must show meaningful progress/status and safe cancellation where supported.
- No decorative-only buttons, inert switches, fake progress, unsafe transfer replay, or placeholder routes.
- Keep local file management free and offline-first; do not add analytics, ads, paid SDKs, or a service dependency.
- Preserve Android-native permission and SAF flows. Never simulate Root/Shizuku access.
- Keep the standalone Liquid Glass Studio removed.
- Cloud direction: Google Drive only, with an explicit user-initiated reconnect after app reopen. Do not surface Dropbox, OneDrive, or generic WebDAV as cloud providers; network WebDAV remains a separate protocol capability where already supported.

## Screen and feature inventory

| Surface | Existing responsibilities to preserve | Redesign / audit focus |
|---|---|---|
| Main navigation | Files/Home, Storage, Tools, Settings, nested tool stack, Back handling | Consistent selected state, icon sizing, accessible labels, restrained motion, predictable transitions |
| Home | Search, storage snapshot, bookmarks, quick access, recent files, file categories, QR scanner, shortcuts | Unified page header, clear hierarchy, compact actionable cards, no duplicate entry points |
| Files | Folder navigation, breadcrumbs, list/grid, sort, search, hidden files, selection, dual pane, context menus, Open with, SAF entry, bookmarks/tags, properties | Dense readable rows, consistent toolbars/sheets, clear selection mode, accessible gestures with visible alternatives |
| File operations | Copy, move, paste, rename, delete, archive/extract, share, undo/recycle, background transfer queue | One coherent progress surface, explicit state/status, pause/resume/cancel only when supported, refresh after completion, no replay of uncertain operations |
| Storage | Device usage, inventory, large files, duplicates, cleanup, tags, private space, recycle bin, transfer history, SAF browser | Shared category/card system, scan progress and partial-result messaging, review-before-delete, recovery states |
| Tools | Apps/APK, signing, DEX/Smali/ARSC/AXML, terminal, Root/Shizuku, network storage, Wi-Fi Share, streaming, file-based editors/viewers | Consistent nested top bar, searchable task categories, clear unsupported/error states, stable tool-specific controls |
| Cloud | Google Drive authentication, account label, quota, browse/search, upload/download/folder actions, encrypted token vault | Google Drive-only language; no automatic reconnect; explicit Connect/Sync; no Dropbox/OneDrive cloud-provider labels |
| Wi-Fi Share | QR pairing, send/receive, history, previews, file actions, progress | Same-network explanation, sender/receiver state clarity, transfer feedback, safe cancellation and history actions |
| Settings | Appearance, design themes, icons, file defaults, search, bookmarks, editor/HTML/hex/image, storage permissions, cloud, advanced access, backup, About | Grouped hierarchy, every visible preference mapped to actual SettingsStore behavior, remove obsolete/duplicate options |
| Accessibility / lifecycle | TalkBack, font scale, reduced motion, rotation, process recreation, revoked grants | Content descriptions, focus order, scalable layout, reduced-motion respect, no gesture-only action |

## Shared design language

- Calm, premium iOS-inspired Liquid Glass; use translucency for meaningful surfaces only.
- Consistent page-title hierarchy, section labels, card radii, spacing, icon frames, and action alignment.
- Use the active palette/accent rather than unrelated hard-coded tab colors.
- Preserve Light, Dark, AMOLED, and Transparent material behavior.
- 3D/crystal icons retain their own artwork colour; glass reflections must not wash all symbols blue.
- Short spring press feedback; avoid perpetual sweeps, heavy list blur, or per-row shaders.
- Keep file rows compact and prioritise names, sizes, dates, and actions over decoration.
- Stable lazy-list keys, bounded work, and IO dispatch remain architectural requirements.

## Implemented in this branch so far

- Added a shared page-header primitive for consistent title, eyebrow, subtitle, and action alignment.
- Reused the shared header for the Home dashboard, Storage and Tools tab pages, and Settings large title.
- Added a shared glass top bar for nested tool screens and applied it to ToolScaffold.
- Replaced unrelated fixed bottom-navigation icon colours with the active theme accent and muted inactive state.
- Removed nested coloured icon chips from Tools tiles/category headers and switched Home Quick Access to the shared dimensional icon renderer.
- Added expandable, searchable task categories to Tools without dropping any existing shortcuts.
- Ported QR camera permission and lifecycle handling, moving startup SAF/path validation off the UI thread, and added transfer cancellation safeguards/tests.
- Moved Wi-Fi Share file metadata/history work off the UI thread and made the received-file list expandable.
- Applied the shared glass top bar to Google Drive and made the screen require an explicit user action to reconnect after app reopen.
- Applied the shared page header and theme-aware selected state to Wi-Fi Share Send / Receive / History navigation.
- Updated cloud labels to identify Google Drive rather than Dropbox/WebDAV cloud providers.

## Verification still required

- Fetch and inspect the final branch diff for unintended changes and stale imports.
- Run Kotlin unit tests, Rust tests, instrumentation compilation, debug/release APK builds, dependency/license checks, and security scan in GitHub Actions.
- Fix every reproducible compiler/test failure before requesting review.
- Inspect PR #159 separately before deciding whether any of its reliability changes should be integrated; its base commit predates the current main and must not be merged blindly.
- Physical Android 16 handset validation is still required for visual density, touch targets, TalkBack, large fonts, reduced motion, file operations, Google Drive manual reconnect, Wi-Fi Share, SAF providers, and sustained memory/performance.
- No hardware-only validation is claimed from source review or CI.

## Completion rule

This document tracks a single consolidated delivery. It does not declare the whole redesign complete merely because shared components have landed. The branch is ready for review only after the automated build/security gates pass and the changed screens have been source-checked; device-only checks must remain explicitly marked open until run on the user's handset.
