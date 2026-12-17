# Phase 18 — Storage Inventory Memory and Checkpoint Safety

## Objective

Keep the existing inventory limits meaningful on wide local directories and SAF trees, and avoid temporary duplicate buffers while persisting scan state. This phase preserves the current Home/Storage/Tools navigation and existing inventory UI.

## Implemented

- Local shared-storage inventory traversal uses `Files.newDirectoryStream` and processes one child path at a time instead of materializing a complete `File.listFiles()` array.
- Local inventory refresh after file operations uses the same incremental directory iteration.
- SAF inventory scanning and SAF inventory refresh use `DocumentsContract` child-document cursors. Each row is consumed incrementally; the scanner can enforce its file/directory budgets and cancellation checks without first constructing a `DocumentFile[]`.
- SAF cursor rows use the provider's document ID, display name, MIME type, size and modified timestamp. Failed/unsupported provider queries are reported as inaccessible or as a truncated refresh, rather than silently treating the tree as empty.
- Scan checkpoints are read line-by-line and written directly to a bounded stream. The 64 MiB cap is enforced while bytes are written; a large intermediate String/byte array is no longer constructed.
- Inventory snapshots are serialized directly to a bounded stream and loaded through a buffered input stream. The existing 16 MiB file cap and atomic backup/restore behavior remain.
- Checkpoint save validates pending-directory and entry counts against the scan's configured budget.
- Regression tests cover checkpoint count rejection, snapshot byte-budget enforcement, checkpoint recovery and snapshot round trips.

## Resource limits retained

- Offline inventory: at most 50,000 retained entries and depth 24.
- Checkpoint file: at most 64 MiB.
- Completed inventory snapshot: at most 16 MiB.
- SAF and local refresh retain the existing 5,000-file / 5,000-directory refresh caps.

## Verification boundaries

- CI must pass Android unit tests, Rust tests, instrumentation compilation, APK packaging, dependency/license audit and source security scan.
- Actual Android 16 testing is still required with a very wide local folder, large nested trees, removable storage, revoked SAF grants, and multiple document-provider implementations.
- Some third-party document providers may internally buffer results before exposing their cursor; KayX now consumes the public cursor incrementally, but cannot control undocumented provider-side allocation or responsiveness.
- The inventory remains read-only. It does not delete, move or modify scanned files.
