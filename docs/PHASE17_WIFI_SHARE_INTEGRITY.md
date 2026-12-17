# Phase 17 — Wi-Fi Share Integrity and Session Safety

## Scope

This phase hardens the existing native KayX Share flow without replacing its UI or changing the same-Wi-Fi / hotspot requirement.

## Implemented

- Sender calculates a streaming SHA-256 digest for each selected file and returns it in the file response header.
- Receiver calculates SHA-256 while writing the temporary file and compares it before publishing the final file. A mismatched or truncated file is rejected and the temporary file is deleted.
- Receive flow retains its coroutine job and exposes a Cancel receive action. Cancellation closes the active socket immediately, then removes the current partial `.part` file through the existing `finally` cleanup.
- Sharing sessions expire after 10 minutes; expired URLs return HTTP 410. Sender can regenerate a fresh QR session without reselecting files.
- File list is bounded to 256 entries and 1 MiB; receiver rejects unknown/oversized manifest lengths, invalid file counts, and overlong filenames.
- UI explicitly warns that local sharing currently uses unencrypted HTTP and should only be used on a trusted private Wi-Fi/hotspot. It also explains the bearer-link risk and session expiry.
- Added JVM regression tests for the SHA-256 known vector and content-change detection.

## Security boundary

This is integrity and exposure-window hardening, not end-to-end encryption. HTTP traffic is still readable by an attacker able to observe the local network, and possession of the QR/link grants access during the active session. The UI now discloses this clearly. TLS with authenticated peer identity / certificate fingerprint pairing remains future work; do not describe this phase as encrypted.

## Verification

- Unit tests added: `KayXShareIntegrityTest`.
- CI must verify Kotlin compilation, unit tests, instrumentation compilation, APK packaging, dependency/license checks and source security scan.
- Real Android 16 two-device testing is still required for cancellation during a slow read, checksum mismatch, session expiry, reconnect/regenerated QR, large files and hotspot interoperability.
