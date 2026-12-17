# Phase 18 — Google Drive Reliability

## Scope

Harden the existing Google Drive-only integration while preserving explicit, manual authorization. KayX does not automatically reconnect when the app is reopened.

## Implemented

- Drive folder listing now uses 500-item API pages and an initial 5,000-item in-memory window instead of accumulating every page in an unbounded list.
- Added an explicit **Load 500 more files** action. Incremental loading continues up to a 50,000-item safety ceiling; the UI reports when that ceiling is reached.
- Added unit coverage for page-window boundaries, truncation math and invalid pagination inputs.
- HTTP 401 responses are classified as expired/revoked Google authorization. KayX returns to the disconnected state, retains the account label, and prompts the user to reconnect manually.
- Drive upload streams from the selected content URI in bounded 128 KiB chunks and reports bytes transferred.
- Drive download streams to a pending MediaStore item in bounded 128 KiB chunks, reports bytes transferred and publishes the item only after a complete response.
- Upload/download use cancellable OkHttp calls. Cancel closes the active call; failed or cancelled downloads delete the pending MediaStore row rather than exposing a partial file.
- Screen-scope cancellation also cancels an active cloud request.

## Boundaries

- This phase does not add automatic token refresh or background reconnection. When the Google access token expires, the user must explicitly reconnect.
- Google Workspace document export (Docs/Sheets/Slides) is not added here; those files continue to report that export is unsupported.
- The 50,000-item folder ceiling is deliberate. Users can open subfolders; local search only covers items currently loaded. The UI reports the cap rather than implying that the entire folder was loaded.
- Transfer progress is based on bytes read from the content provider or response stream. If the provider/server does not supply a known total, the UI uses indeterminate progress plus a transferred-byte count.

## Verification gates

CI must pass Kotlin unit tests, instrumentation compilation, APK packaging, dependency/license audit and source security scan. Real Android 16 validation remains required for Google sign-in/revocation, slow/cancelled upload and download, large files, process backgrounding, and a folder with more than 5,000 entries.
