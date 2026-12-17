# KayX security and storage audit status

This status separates code changes from validation. A GitHub CI pass does not replace Android device testing.

## Completed in the current follow-up (pending CI and device verification)

### Rust core
- Rust duplicate detection uses hashes only as candidate filters, then verifies bytes; the Kotlin fallback now uses SHA-256 and byte-for-byte comparison too.
- Bounded native recursive scan to 50,000 files, 100,000 directories, 250,000 directory entries and depth 32; JNI serialization is capped at 32 MiB. Symlink directories are not followed. These values match `rust/kayx-core/src/scan.rs` and `rust/kayx-core/src/lib.rs`.
- Native scans now skip `.KayXRecycleBin` as well as Android/Trash thumbnail directories.
- Hardened AXML chunk arithmetic, declared-file bounds, string-pool offset/length checks, 256-level nesting and 64 MiB input/output limits.
- Added JNI limits for AXML byte arrays, duplicate path count/size and hex-dump output.

### Root and Shizuku
- Settings status checks no longer execute `su`; root authorization is requested only when a user explicitly runs a root operation.
- Root command stdout/stderr are drained concurrently with per-stream caps; execution timeout is clamped and timed-out processes are forcibly terminated.
- Shizuku AIDL protocol v2 now forwards the requested timeout and uses newline-separated Base64 fields instead of NUL separators, preserving binary data through Binder.
- Shizuku output is capped at 192 KiB per stream to keep the encoded transaction under Binder limits.
- Root path arguments use shell quoting and `--`; recursive delete refuses blank paths and critical filesystem roots.
- Root terminal cwd quoting and per-command output memory limits were added.
- Binary `head` previews are encoded before the text transport and decoded losslessly in the caller.

### Recycle Bin
- Added 30-day expiry calculation, daily unique WorkManager purge with retry/backoff, and an app-resume fallback.
- Added expiry countdown to the Recycle Bin UI.
- Index writes are staged and synced; previous index is recoverable after interrupted replacement.
- Trash intent is journaled before moving the source; missing payload records are cleaned, and old unindexed payloads are purged only after the retention window.
- Purge is repeatable and does not purge entries younger than 30 days.

### Private Space
- Added streaming AES-256-GCM per-file encryption with authenticated decryption; unauthenticated plaintext is never published from the temporary output.
- Random vault key is wrapped first with a PBKDF2-HMAC-SHA256 PIN-derived key, then with a non-exportable Android Keystore AES-GCM key.
- Existing app-private plaintext files are migrated on first successful PIN unlock. Encrypted files are verified by decrypting to a temporary tree and comparing SHA-256 before the vault is committed.
- Plaintext staging is wiped after successful lock; app backgrounding and leaving the private browser trigger lock attempts, and the UI requires PIN again.
- Locked private-space paths are not exposed to file-browser move operations; the home tile counts encrypted files while locked.
- Added AES-GCM round-trip, tamper rejection and wrong-key tests.

## Still requires validation / remaining risks

1. **CI:** Run full Android unit tests, Rust `cargo test`, AIDL generation, and debug APK build on the PR commit. The Rust NDK packaging path must also be checked in CI.
2. **Root/Shizuku device tests:** Verify real root prompt behavior, Shizuku v2 service binding, binary preview bytes, command timeout, stop behavior and output truncation on Android 8–16. Current timeout forcibly terminates the direct shell/service process; descendant process-tree termination still needs device validation and may need a process-group strategy.
3. **Private Space device tests:** Verify Android Keystore key creation/recovery on supported devices, first-unlock migration of legacy plaintext, large-file streaming, wrong PIN, tampered ciphertext, app background/foreground and process-death recovery. Android flash storage cannot guarantee forensic secure erase; the app deletes plaintext staging after vault verification but this is not a claim of physical-media sanitization.
4. Private Space filenames and directory names remain visible inside KayX's app-private vault directory; file contents are encrypted. Do not back up or export the app's Keystore key.
5. Recycle-bin automatic purge runs when KayX returns to the foreground; it is not a background WorkManager job when the app is never opened.
6. Manual destructive-operation checks and real-device regression tests remain required before release.

## Earlier completed work retained
- APK signing identity matching and transactional key/certificate replacement.
- DEX parsing bounds/checksum validation and APK DEX replacement verification.
- Existing ARSC/AXML Kotlin parser hardening and previous PIN-hash migration.
- Existing file-browser/search changes.

No release-ready claim is made until the fresh CI run and physical-device tests pass.


## Network storage hardening (Phase 6 completion branch)

- FTP/explicit FTPS: FTPS performs AUTH TLS before credentials, verifies certificate and hostname, protects data channels, and fails closed without TLS downgrade. Active data/control sockets can be cancelled.
- SFTP: requires a user-imported OpenSSH `known_hosts` file and `StrictHostKeyChecking=yes`; unknown host keys are rejected.
- SMB: configured for SMB 3.0+ only, with encryption and signing required and bounded socket/operation timeouts.
- WebDAV: HTTPS only, platform certificate/hostname verification, redirects disabled, response-size bounds, DOCTYPE/external entity protections, and same-origin response href checks.
- Remembered network passwords are opt-in and encrypted with an Android Keystore AES-GCM key; credential ciphertext is bound to the connection profile ID.
- The unified Network Storage screen supports browsing and common file operations; transfer cancellation closes the active protocol connection/request.
- SFTP downloads resume from a retained local partial file after checking the current remote file size against the local offset. JVM tests cover negative, valid, and oversized offsets.
- FTP/explicit FTPS downloads use server-confirmed SIZE plus REST offset validation; a disposable local FTP server test exercises SIZE → EPSV → REST → RETR.
- WebDAV downloads require HEAD Content-Length plus a strong ETag or Last-Modified validator, send If-Range, and reject responses unless HTTP 206 and the complete Content-Range match the expected offset and size.
- SMB3 downloads use an opened-handle size/timestamp fingerprint persisted beside the local partial; missing or changed fingerprints reject and discard the partial.
- Resumable uploads remain unimplemented; do not append or overwrite remote partials without a persistent transfer identity and protocol-specific verification.
- **Still pending before Phase 6 completion:** disposable real-server integration tests for FTPS, SFTP, SMB3 and WebDAV, Android Keystore/device tests, physical-device validation, and final CI on the completed PR head. CI success alone is not a substitute for server/device tests.


## Static scanner findings reviewed

- MD5/SHA-1 in `ChecksumRepository` are compatibility outputs for user-requested legacy checksums only; they are not used for authentication or duplicate proof.
- `PBKDF2WithHmacSHA1` remains only to verify an existing legacy PIN before migrating the stored verifier to PBKDF2-HMAC-SHA256.
- PackageInstaller's install-status PendingIntent is intentionally mutable on Android 12+ because the package installer fills status extras into the callback Intent.
- Cleartext networking is limited to `127.0.0.1` and `localhost` for the in-app local preview server.
- MobSF's task-hijacking warning must be cross-checked against the built/merged manifest: Gradle sets targetSdk 34 and MainActivity has an empty taskAffinity. Confirm this in the produced APK before release.
- Informational MobSF checks for screenshots, root detection, TLS pinning and certificate transparency remain product-hardening decisions; they are not treated as build blockers for this offline file manager.
## Repository-wide audit follow-up — 2026-12-14

### Confirmed security issue fixed in audit branch
- The latest MobSF report identified app-wide cleartext HTTP as an ERROR: network_security_config.xml permitted cleartext globally and the manifest repeated usesCleartextTraffic=true.
- The app now defaults to TLS-only and grants cleartext HTTP only to 127.0.0.1 and localhost for the in-app HTML preview.
- KayX Share receive previously used HttpURLConnection to contact a user-scanned private-LAN peer, which would be blocked by a strict cleartext policy. It now uses a bounded HTTP/1.1 raw-socket client restricted to numeric private/loopback IPv4 hosts, the expected token/index request path, HTTP 200 only, bounded headers, a required Content-Length, and exact-length reads. Redirects and truncated bodies are rejected.
- Added JVM regression tests for valid response bodies, truncated transfers, redirects, public IP rejection, and malformed paths.
- CI now asserts that global cleartext remains disabled and the only cleartext HTTP exceptions are loopback hostnames.
- KayX Share's sender socket now binds only to the selected Wi-Fi IPv4 interface; when Wi-Fi is unavailable, its dormant listener binds to loopback instead of all interfaces.
- KayX Share sender also uses a bounded worker pool/queue and limits request-line/header sizes and counts; excess connections are closed instead of creating unbounded threads.
- The local HTML preview server now uses a bounded worker pool/queue and enforces request-line, header-line, total-header-byte, and header-count limits; saturated queues close excess clients instead of spawning unbounded threads.
- Security CI now fails on any MobSF ERROR finding except the reviewed task-affinity false positive; parser warnings remain visible in logs.

### Scanner observations requiring interpretation
- MobSF reports MD5/SHA-1 in the user-facing checksum utility; these are compatibility checksum choices, not authentication, signing, PIN storage, or duplicate-file proof.
- PBKDF2-HMAC-SHA1 is used only to verify and migrate legacy PIN records; new PIN records use PBKDF2-HMAC-SHA256.
- PackageInstaller's mutable PendingIntent is intentional because Android's installer fills result extras into the callback.
- WebView JavaScript is restricted to a packaged local animation asset, network loads and content access are disabled, file-to-file/universal access is disabled, and all navigations are blocked. The JavaScript bridge exposes only ready/failed presentation callbacks.
- MobSF's task-hijacking ERROR is a known scanner false positive against the source manifest: the app targets SDK 36 and MainActivity has an empty taskAffinity; the release workflow verifies targetSdk 36 in the built APK.
- MobSF 1.2.0 emits a partial-parsing warning on a Kotlin when arrow in OfflineStorageScanCheckpoint.kt; Kotlin compilation and unit tests remain the compiler authority. The warning is retained as a scanner limitation, not silently treated as a clean parse.

### Remaining full-audit gates
- Android 16 physical-device validation, real network-server protocol matrix, SAF provider matrix, root/Shizuku lifecycle, TalkBack/font scaling/reduced-motion, and sustained memory/performance profiling remain unverified until executed on hardware or test servers.
- A green CI run does not close those runtime gates.

## Phase 18 — Google Drive reliability (CI verified; device verification pending)

- Google Drive listing now pages in 500-item requests, initially retains at most 5,000 entries, and exposes a Load more action up to a 50,000-entry safety ceiling.
- A 401 authorization response returns KayX to the disconnected screen with the saved account label and a manual reconnect prompt; automatic reconnect remains disabled.
- Upload and download stream in bounded 128 KiB chunks and report transferred bytes. The active OkHttp call is cancellable; incomplete pending downloads are deleted on failure/cancel.
- JVM tests cover page-limit arithmetic and invalid pagination inputs.
- CI verified: final PR head Build and Test run `50071353894` and Security Scan run `50071353329` succeeded; the merged `main` push Build and Test run `50169788983` and Security Scan run `50169788584` also succeeded.\n- Still required: Android 16 device tests for expired authorization, slow/cancelled transfers, large files and folders exceeding 5,000 entries.

## Phase 18 — Storage inventory memory safety (merged; CI verified; device verification pending)

- Local inventory scans and local post-mutation refreshes now use incremental `Files.newDirectoryStream` iteration rather than materializing whole-directory `File.listFiles()` arrays.
- SAF inventory scans and post-mutation refreshes now read child documents from `DocumentsContract` cursors and enforce the existing scan/refresh budgets row-by-row.
- Checkpoint parsing is line-streamed; checkpoint serialization writes through a 64 MiB bounded stream instead of constructing a whole-file String and byte array.
- Inventory snapshot serialization/loading is streamed; the existing 16 MiB cap and recoverable backup behavior remain.
- Added regression tests for checkpoint entry/pending budget rejection and snapshot writer byte-limit enforcement.
- See `docs/PHASE18_STORAGE_INVENTORY_MEMORY_SAFETY.md` for scope and validation gates.
- CI verified: final PR head Build and Test run `50071353894` and Security Scan run `50071353329` succeeded; the merged `main` push Build and Test run `50169788983` and Security Scan run `50169788584` also succeeded.\n- Still pending: Android 16 stress testing across wide folders, large nested trees, removable storage and multiple SAF providers. Provider implementations may still buffer internally behind their cursor API.


## Verification update — 2026-12-18

- Phase 18 Google Drive and Storage Inventory changes are merged on `main` at `1f01cb8a41577a2aba2e6792395d4908451daf7f`.
- Build and Test passed on the final Phase 18 PR head (run `50071353894`) and on the merged `main` push (run `50169788983`).
- Security Scan passed on the final Phase 18 PR head (run `50071353329`) and on the merged `main` push (run `50169788584`).
- These CI results do not close Android 16 physical-device, SAF-provider, network-server, accessibility, or sustained-performance validation.

## Phase 19 — File-operation courier progress reliability

- The bottom courier card now uses a separate animation phase for the courier's position; the actual transfer percentage remains on the runway and in the percentage label.
- This prevents the courier from racing to the far edge merely because byte/item progress advanced quickly while the operation is still finalizing.
- A pure position helper has JVM tests for active animation bounds and the completed destination state.
- Repository asset inspection found `FileActionScene3D.kt` loads `file:///android_asset/fileop/three.min.js`, but the packaged `app/src/main/assets/fileop/` directory currently contains only `index.html`. The WebGL scene therefore cannot be considered verified; the native Canvas courier fallback remains the reliable renderer. A bundled 3D runtime/asset is still needed before claiming the 3D scene works.
- CI and device verification for Phase 19 are pending until its PR workflow completes.
