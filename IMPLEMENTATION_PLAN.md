> Status note (2026-12-11): This plan contains historical phase checklists that were not rewritten after later merged work. Do not treat old unchecked items or the earlier 'current delivery boundary' text as authoritative current status. Phase 8's source-level feature/UI mapping is in `docs/PHASE8_FEATURE_UI_AUDIT.md`; the current end-to-end regression baseline and remaining gates are in `docs/PHASE9_END_TO_END_AUDIT.md`.

# KayX — iOS Glass / Complete Edition

## Product rules

- All local features are free; no VIP, subscription, purchase, or remote feature-unlock path.
- Offline-first: file browsing and local tools must work without an account or application server.
- No analytics, advertising SDK, or unnecessary telemetry is to be added.
- Privileged operations must use Android's real user-granted capabilities (SAF, root, Shizuku, etc.); never simulate elevated access.
- Network file protocols, if implemented, connect directly to user-selected servers and must not be required for local functionality.

## Source inventory (from the supplied KayX project)

### Existing source modules

- File browsing: `FileBrowserScreen`, `FileBrowserViewModel`, `FileRepository`, `FileOps`, `ExternalOps`, `RecycleBin`.
- Home, settings, storage: `HomeScreen`, `SettingsScreen`, `StorageScreens`, `StorageScanner`, `TagsAndPrivate`.
- App/APK and reverse-engineering utilities: `AppManagerScreen`, `ApkRepository`, `ApkSignRepo`, `AxmlDecoder`, `DexRepository`, `DexAssemblyRepository`, `SmaliRepository`.
- Archive and integrity tools: `ArchiveRepository`, `ArchiveEdit`, `MultiExtract`, `ChecksumRepository`.
- Editor/media/system utilities: `EditorTools`, `SyntaxHighlighter`, `MediaTools`, `SystemTools`.
- UI foundation: `Theme`, `Glass`, `IosComponents`.

A source module is not proof that every workflow is complete or works on every Android version. Each item below needs runtime verification.

## Delivery phases and acceptance criteria

### Phase 1 — Build and correctness (current)
- [x] Repair the reported Kotlin type error in `FileRepository.kt` by normalizing the nullable `Array<File>` to a list before merging, then converting to an array.
- [x] Add focused repository unit tests for create/list/rename/search and unsafe-name rejection.
- [x] Add transfer tests for KEEP_BOTH conflict handling, progress reporting, and rejecting copy-into-self.
- [x] CI now runs unit tests, builds the debug APK, and verifies the APK artifact on pushes, pull requests, and manual runs.
- [ ] Run CI on GitHub and resolve any newly surfaced compiler/test errors.
- [ ] Add device tests for scoped storage, SD cards, SAF, and Android 13–16 behavior.
- [ ] Integrate persisted SAF tree grants into browsing and file operations. The current picker stores permissions, but the main UI still gates entry on all-files access and the file browser uses `java.io.File`.

### Phase 2 — iOS 26 visual system (current partial)
- [x] Retain the existing iOS-inspired grouped surfaces, large title components, segmented controls, light/dark/AMOLED palettes, and glass cards.
- [x] Add subtle content-size animation to dashboard groups and file rows; animate file-icon tint when selection changes.
- [x] Add long-press haptic feedback and meaningful file-type accessibility descriptions.
- [ ] Unify navigation transitions, sheets, context menus, haptics, and reduced-motion behavior.
- [ ] Verify contrast, font scaling, TalkBack labels, and landscape/tablet layouts.

### Phase 3 — File manager completeness
- [x] Source exists for browsing, sorting, search, multi-select, file operations, recycle bin, bookmarks, tags, and private space.
- [x] File-list icons cover expanded archive, image, audio, video, PDF, source, text, font, office, ebook, database, disk-image, and APK formats.
- [x] Copy/move now exposes item-level progress in the browser header.
- [ ] Validate copy/move/delete conflict handling, partial failures, symlinks, large folders, and cancellation.
- [ ] Add durable operation queue with progress, pause/resume, retry, and notification actions.
- [ ] Add undo/redo journal and duplicate/large-file workflows with safe deletion confirmation.
- [ ] Add thumbnail caching and bounded-memory media previews.
- [ ] Add cross-root global search, grid/list mode, settings backup/restore, persistent operation notifications, and undo for move/delete.

### Phase 4 — Advanced Android access
- [x] Replace the current Shizuku placeholder with the official Shizuku API (api/provider 13.1.5, user service via AIDL) and the explicit Shizuku permission flow. Root explorer can use Shizuku as its backend (Settings → Advanced access). Not yet build-verified on a device.
- [ ] Implement and test Dhizuku only where its supported API and device-owner requirements permit it.
- [ ] Make root detection and root command execution separate states; request root only after a user starts a privileged action.
- [ ] Keep SAF and normal storage paths fully functional when privileged access is unavailable.

### Phase 5 — Archive, APK, editor and media
- [x] Source modules exist for archive operations, APK inspection/signing, DEX/Smali, XML decoding, checksums, text/code editing, and media viewing.
- [ ] Verify supported archive formats and encrypted archive behavior against real sample files.
- [ ] Verify split APK install flows and package-installer permission handling.
- [ ] Add editor recovery/autosave, large-file safeguards, and encoding detection.
- [ ] Verify media codecs and unsupported-format messaging.

### Phase 6 — Network storage
- [x] Add independent FTP/explicit FTPS, SFTP, SMB2/3, and WebDAV clients; expose all four protocols in the Network Storage browser.
- [x] Store remembered network passwords through the Android Keystore AES-GCM credential store; saving is opt-in and credentials are not logged.
- [x] FTPS verifies TLS certificates and hostnames with no downgrade; SFTP requires a verified OpenSSH `known_hosts` file and strict host-key checking; WebDAV requires HTTPS, rejects redirects, and hardens XML parsing against XXE; SMB requires SMB3 encryption and signing.
- [x] Add bounded remote listing/path validation and a user-visible cancel action for active transfers.
- [x] Keep protocols optional and connect directly to user-selected servers; no KayX proxy/server dependency.
- [x] Add verified-offset resumable SFTP downloads: interrupted partial files are retained, remote size is checked before resuming, and progress continues from the existing byte offset.
- [x] Add FTP/FTPS resumable downloads using a server-confirmed SIZE response, validated local offset, and REST before RETR; retain stable partial files only for FTP/FTPS and SFTP.
- [x] Add WebDAV resumable downloads using HEAD Content-Length, strong ETag or Last-Modified validators, If-Range, and strict 206 Content-Range validation before appending.
- [x] Add SMB resumable downloads using an opened-handle size/timestamp fingerprint persisted beside the partial file; reject changed/missing fingerprints and discard mismatched partials.
- [ ] Add protocol-safe resumable uploads; each needs protocol-specific offset/validator checks before retaining partial data.
- [ ] Add automated protocol integration tests against disposable FTP/FTPS, SFTP, SMB3 and WebDAV servers (local FTP REST resume test added; FTPS/SFTP/SMB3/WebDAV server coverage remains); add Android Keystore/device tests.
- [ ] Verify the new clients and unified UI with the full Android build, security scan, and physical-device testing before marking Phase 6 complete.

### Phase 7 — Performance, accessibility and release

- [x] Bound the on-device search metadata cache to 50,000 entries per root and two cached roots, preventing repeated searches across several large directories from retaining an unbounded amount of metadata on low-memory devices.
- [x] Surface index-cap truncation through the existing search result flag; capped results are explicitly marked partial rather than silently presented as exhaustive.
- [x] Add regression tests for index-cap reporting and cache invalidation after filesystem changes.
- [ ] Profile large directories, search, storage scans, and thumbnails on low-memory devices.
- [x] Replace one-Future-per-top-level-folder traversal with a fixed worker pool consuming a shared directory queue; cap active workers at four, preserve symlink exclusion/depth limits, and propagate cancellation/failures.
- [x] Queue the storage root itself so wide roots are processed concurrently without first copying every top-level directory into a second in-memory list; add zero-depth and parallel-worker regression tests.
- [ ] Audit remaining recursive/background work and profile scans on low-memory devices.
- [ ] Add crash-free smoke tests, accessibility checks, and release/minified build verification.
- [ ] Verify APK permissions and third-party license notices before release.

## Current delivery boundary

The current follow-up adds item-level copy/move progress, expanded file-type icon/accessibility mapping, long-press haptics, and transfer-focused unit tests. Progress is per top-level selected item; it is not a byte-level progress meter and does not yet support pause/resume or cancellation.

This update repairs the specific build-log compiler error, improves file-type icon coverage and selection animation, adds dashboard content-size transitions, introduces repository unit tests, and strengthens CI. It does **not** claim that Root/Shizuku/Dhizuku, FTP/SFTP/SMB/WebDAV, durable background queues, undo/redo, or complete Android 15/16 compatibility are implemented; these remain explicit follow-up phases. A full Android build cannot be certified until the updated GitHub Actions workflow runs successfully or an Android SDK/Gradle environment is available.


## Latest hardening pass
- [x] Upgrade private-space PIN storage to salted PBKDF2-HMAC-SHA1 (120,000 iterations) with legacy SHA-256 migration after successful verification.
- [x] Run PIN derivation and verification on `Dispatchers.IO` rather than blocking Compose UI.
- [x] Guard cleanup deletion to regular files canonically contained within shared storage; reject external symlink targets and duplicate paths.
- [x] Add JVM tests for PIN derivation and cleanup deletion boundaries.
- [ ] Validate the changes with a real Gradle/Kotlin build and Android device tests; this environment does not currently have the Android build toolchain.


## Recycle-bin safety follow-up
- [x] Validate recycle-bin entry IDs before resolving payload paths; reject traversal and path separators.
- [x] Validate indexed original paths remain within shared storage and outside the recycle-bin directory.
- [x] Apply the same original-path validation before trashing and restoring entries; reject symlinks resolving outside shared storage.
- [x] Add JVM tests for traversal IDs, out-of-root paths, recycle-bin self-reference, and escaping symlinks.
- [ ] Run the new tests in Android Gradle CI and verify restore/trash behavior on device storage.


## File-browser follow-up (2026-11-15)

- [x] Separate left/right pane selection state and route selection actions to the active pane.
- [x] Preserve independent selection visuals in dual-pane mode.
- [x] Support cross-pane copy/move using the existing clipboard and active destination pane.
- [x] Add explicit MIME mappings and tap-to-open routing for PDF, Microsoft Office, and OpenDocument formats.
- [x] Route APK taps directly to Android's package installer flow.
- [ ] Verify on a real Android device with installed PDF/Office handlers and unknown-app installation permission.
- [ ] Run Gradle compilation and unit tests in an Android SDK environment.


## Polish & hardening pass (2026-11-15)

- [x] Navigation state (open folder, Settings, tool stack) now survives configuration changes via `rememberSaveable`; the activity also handles rotation/size/font-scale changes without recreation so unsaved editor text isn't lost on rotate.
- [x] Manifest: `allowBackup=false` plus `data_extraction_rules.xml` so private-space PIN records, tags and settings are never cloud-backed-up or device-transferred; `supportsRtl`, predictive-back opt-in, `adjustResize` for the keyboard.
- [x] Accessibility: TalkBack labels on previously unlabeled toolbar/selection/back buttons in the file browser and every tool screen.
- [x] Deprecations: directional icons moved to `Icons.AutoMirrored.Filled.*` (correct in RTL); `Divider` replaced by `HorizontalDivider`/`VerticalDivider`.
- [x] Home: the toolbar button that opens the file browser now uses a folder icon instead of a misleading search icon.
- [ ] **Not yet compiled or run.** These edits were made without a Gradle/Android SDK; run `gradle testDebugUnitTest assembleDebug` (or push to trigger CI) before release.
- [x] CI log (2026-11-15): fixed `FileBrowserScreen.kt` type mismatch — `ExternalOps.isOfficeOrPdf` takes a `File`, callers passed a `FileItem` (3 call sites). Migrated deprecated `kotlinOptions` to `compilerOptions`.

## Update: Shizuku, 3D themes, file time
- Shizuku: `data/advanced/ShizukuShell.kt` + `ShizukuUserService.kt` + `aidl/.../IUserService.aidl`; `RootShell.run` routes to Shizuku when Settings → "Root explorer uses" is Shizuku.
- Backgrounds: Settings → Appearance → Background (Off / Glow / Aurora / Orbs / Cubes). Animated styles are drawn in the draw phase only.
- 3D icons: `ui/Icon3D.kt` (`Tile3D`, `Icon3D`), toggle in Settings → Appearance.
- File/folder rows now show size · date **and time** (`ui/Format.kt`).

## Update: gestures + smart folder icons
- Row swipe-select now drags the row itself; selects at 70 % of the row width (`SwipeSelect.kt`).
- Long-press timeout 650 ms app-wide (Theme.kt).
- Pull-down: dual pane = short pull selects that pane, long pull also refreshes; single pane = refresh only (`PullHost`).
- Folder icons follow content (`ui/FolderKind.kt`, toggle in Settings).



## AI feature removal

- [x] Remove the embedded assistant, chat UI, voice input/output, local model/embedding runtime, model training assets, phone-action integrations, notification listener, and AI-only permissions. AI will be developed as a separate application.


## Kinetic Liquid Glass UI refresh (2026-12-02)

- [x] Replace Home category and Quick Access tiles with a compact layered glass treatment, consistent 3D icon tiles, gradient edge highlights, depth, and spring press/tilt feedback.
- [x] Upgrade shared GlassCard press response to a spring animation so the interaction language carries into existing screens that use the shared component.
- [x] Add spring scale feedback to the floating bottom navigation dock.
- [x] Use the shared 3D icon language in Tools and Storage navigation rows.
- [ ] Extend the redesigned component language through file-browser toolbars, file rows, storage detail screens, dialogs, and Settings.
- [ ] Verify reduced-motion behavior, touch targets, font scaling, contrast, TalkBack, and performance on a physical Android device.
- [ ] Run the full CI pipeline (testDebugUnitTest, assembleDebugAndroidTest, assembleDebug, assembleRelease) and inspect the resulting APK before merging.

This is a first implementation slice, not completion of the full-app redesign. Existing storage, file, bookmark, quick-access, QR, tool, and navigation callbacks remain connected. No backend or file-operation behavior was intentionally changed.

- [x] Extend selection feedback to file-browser rows with spring scaling, accent rim, and the existing haptic long-press behavior.
- [x] Extend selection feedback to storage category file lists with spring scaling and the shared animated 3D selected icon.
- [x] Add a restrained spring lift to the active Theme Studio card; theme selection and persistence callbacks remain unchanged.

- [x] Extend spring-driven press feedback to shared Settings rows and animate active segmented-control selections.
- [x] Replace flat Settings glyphs with the shared premium 3D icon tiles for a consistent app-wide icon language.
- [ ] Verify Settings interactions, dialogs, accessibility, reduced-motion behavior, and performance on physical Android hardware.

- [x] Apply unified rounded premium surface styling to file Properties, Batch Rename, and conflict dialogs without changing their actions.
- [x] Apply matching rounded surface styling to Storage delete confirmation and copy/move destination dialogs.
- [ ] Add device-level screenshot and startup validation for dialog layouts, font scaling, and dark/AMOLED contrast.


## Tools and Storage dashboard phase (2026-12-02)

- [x] Add spring-driven press feedback to the Home storage destination rows while keeping their existing navigation callbacks intact.
- [x] Animate storage usage bars from their measured values instead of snapping to the final percentage; the read-only system partition remains excluded from usage-bar presentation.
- [ ] Continue the dedicated Tools launcher/card redesign and extend the same interaction treatment to every tool entry point.
- [ ] Verify storage values, animation smoothness, touch targets, reduced-motion behavior, and navigation on a physical Android device.
- [ ] Run Build and Test plus Security Scan on this phase before merge.

This phase is presentation-only: storage paths, StatFs measurements, and destination callbacks are unchanged.

## Complete Liquid Glass UI pass (2026-12-02)

- [x] Replace the Tools list-only launcher with grouped premium glass tiles for Apps/APK, System, Network and Media while preserving the existing Tool navigation targets.
- [x] Upgrade shared ToolRow surfaces used by Storage and other dashboard entries with consistent icon wells, spacing, hierarchy and existing GlassCard spring press feedback.
- [x] Reuse the existing app-wide AnimatedContent tab transitions and shared GlassCard press animation rather than adding continuously-running decorative effects.
- [x] Keep the existing Theme Studio styles (Liquid Glass, Nothing Matrix, Titanium Luxury, Aurora Glass, Crystal Light and AMOLED Pro) and Light/Dark/AMOLED mode selection; no parallel theme state was introduced.
- [ ] Verify this branch with Build and Test and Security Scan.
- [ ] Run physical-device checks for all tabs, font scaling, touch targets, reduced motion, theme persistence, storage values and file operations.

This is a consolidated UI implementation pass. Device-only behavior cannot be certified by CI; retain physical-device validation as a release gate.


## Phase 8 — Feature-to-UI integration audit

- [x] Audit implemented capabilities against Files, Storage, Tools and Settings entry points; record automatic backend-only features separately from user actions.
- [x] Add a discoverable Storage → Storage inventory entry with bounded local/SAF scan, progress, cancellation, checkpoint resume, partial-result warnings and largest-file results.
- [x] Add optional duplicate-group calculation (off by default) to the inventory UI.
- [x] Make the Tools → Network storage description enumerate FTP, explicit FTPS, SFTP, SMB3 and WebDAV.
- [ ] Verify new inventory UI on CI and on Android 16: TalkBack, font scaling, cancellation/resume and persisted SAF grants.
- [ ] Add app-wide transfer history and durable queue controls; current pause/resume/cancel is surfaced in the active browser transfer panel.
- [ ] Complete full-screen runtime navigation audit and verify every displayed control against its actual action.

See docs/PHASE8_FEATURE_UI_AUDIT.md for the feature-to-screen matrix and remaining gaps.

## Phase 8 — Repository-wide Feature-to-UI audit (expanded)

- [x] Map implemented Home, Files, Storage, Tools and Settings capabilities to their actual UI entry points.
- [x] Expose persisted folder-artwork, Recycle Bin, editor soft-wrap/completion/smooth-mode and HTML tap-action settings in Settings.
- [x] Add app-wide transfer history entry points from Home, Storage and Tools.
- [x] Bind transfer history to the existing durable operation/command stores and WorkManager progress.
- [x] Provide safe Pause/Resume/Cancel and terminal-history removal actions; interrupted/uncertain work is shown as Needs review and is never blindly replayed.
- [ ] Complete branch CI, instrumentation, release APK and security verification.
- [ ] Run Android 16 physical-device regression checks for every new UI route and action.
- [ ] Verify all network protocols against test servers and document unsupported resumable-upload workflows.
- [ ] Finish TalkBack, font-scale, reduced-motion, touch-target and performance checks on the target handset.

See `docs/PHASE8_FEATURE_UI_AUDIT.md` for the feature matrix, safety rules and remaining gates.
