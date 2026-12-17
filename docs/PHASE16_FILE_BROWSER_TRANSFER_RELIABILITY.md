# Phase 16 — File Browser and Transfer Reliability

## Objective

Complete one consolidated source-level reliability pass for file browsing and local/SAF transfers. Preserve existing KayX navigation, transfer history, bottom progress UI, undo journal, and manual-review safety. A source/CI pass does not certify Android 16 device behavior.

## Implemented in this phase

### Transfer cancellation and recovery
- A persisted explicit Cancel command for a QUEUED or pre-start CANCEL_REQUESTED operation is finalized as CANCELLED before the worker's generic interrupted-work path.
- Browser startup reconciles a queued cancellation before enqueueing orphaned queued work; a cancelled queued operation is not scheduled again.
- A worker stopped by WorkManager while Cancel is persisted records CANCELLED and clears the recovery marker/command. Non-user interruption remains NEEDS_REVIEW and is never replayed.
- Regression coverage checks pre-start cancellation policy and terminal CANCELLED state through store recovery.

### Browser refresh correctness
- A reload snapshot is now applied only if the directory, search inputs, sort/filter state, dual-pane state, active pane, and active tab still match.
- This prevents a slower search/list request started in one pane/tab from overwriting the view after the user switches panes/tabs while the request is running.
- Transfer completion already invalidates the search cache and calls reload; reload loads both panes together when dual-pane mode is active. Rename, delete, ZIP, extract, duplicate cleanup and undo paths also invalidate/reload after successful mutations.

### Transfer size-estimate safety
- Replaced unbounded local recursive size estimation with an iterative bounded traversal.
- Local traversal skips symbolic links, checks the transfer control during traversal, caps visited entries at 100,000 and retained pending nodes at 10,000.
- SAF estimate traversal uses the same entry/queue caps and checks transfer control between provider operations.
- When an estimate reaches a cap, the estimate returns unknown (0) instead of reporting a misleading partial byte total. Item-count progress remains available; streamed byte progress remains authoritative during the actual transfer.
- Added tests for bounded estimates, unknown totals after truncation, and cancellation checks.

## Existing SAF capability boundary verified

Supported by the current transfer dispatcher and SAF repository:
- Local → SAF copy/move.
- SAF → local copy/move.
- SAF → SAF copy/move.
- Local ↔ local copy/move.
- SAF rename/delete and persisted-grant-aware folder/file creation.
- Streamed transfer progress, per-item durable outcomes, conflict handling, and source-cleanup warnings.

Still intentionally unavailable on SAF/provider locations and must remain clearly explained in the UI rather than pretending to work:
- ZIP creation and archive extraction.
- ZIP alignment, APK signing and media conversion.
- Symbolic-link creation.
- Batch rename and Private Space move.
- Provider-specific sharing where the Android share URI cannot be safely constructed.

Cross-provider REPLACE remains fail-closed until an atomic provider backup/restore transaction is implemented. KEEP_BOTH and SKIP remain the safe options.

## Regression coverage added

- BrowserStateSelectionTest: reject stale reload snapshots after active-pane or active-tab changes.
- StorageTransferRepositoryTest: bounded size-estimate cap, unknown total on truncation, and cancellation checks.
- TransferOperationStoreTest: CANCELLED remains terminal during restart recovery.
- StorageTransferWorkerPolicyTest: explicit pre-start Cancel is terminal, not NEEDS_REVIEW.

## Verification gates

### CI required
- testDebugUnitTest
- Rust tests and JNI/NDK packaging
- instrumentation test compilation
- debug and release APK assembly
- dependency/license and security scan

### Physical Android 16 device required
- Cancel before worker starts, during a small file, and during a multi-GB file.
- Kill the app/process during copy and move; verify no uncertain replay and correct manual-review state.
- Verify dual-pane refresh after local ↔ local, local ↔ SAF and SAF ↔ SAF operations.
- Test at least two SD-card/document providers, revoked read/write grants, read-only grants and provider disconnect.
- Large folder with more than 100,000 entries, low free storage, screen rotation, TalkBack, 200% font scale and reduced-motion setting.
- Confirm bottom robot progress remains visible throughout active work and completed tile hides after the existing five-second retention.

## Completion statement

Source changes and regression tests in this PR form the consolidated Phase 16 implementation. Phase 16 is not release-certified until CI passes and the physical-device matrix above is executed. No Android 16 physical-device result is inferred from source inspection or CI.
