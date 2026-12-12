# Wi-Fi Share — advanced UX implementation

## Delivered in this phase

- ShareIt-inspired Send / Receive mode switch with a distinct pairing-first layout.
- Multi-select Android document picker (`OpenMultipleDocuments`) so users can choose files from local storage and supported document providers without first navigating KayX's file list.
- Selected-file manifest in the UI with filename, human-readable size, remove action, and add-more action.
- QR pairing view plus copy-link and Android Sharesheet actions.
- Receive mode with QR scanning, live receive status, and the existing temporary-file + exact-size validation before final rename.
- Uses KayX's shared glass surface/background and Material theme text tokens rather than introducing a separate preview screen or changing app navigation.
- No subscription, account, cloud relay, or paid SDK added.

## Existing transport boundaries — not misrepresented as complete

The current transport remains a local HTTP pull server protected by a random per-session bearer token. Both phones must already be on the same Wi-Fi / hotspot. The sender screen must remain open. The app does not yet create a hotspot, discover peers automatically, negotiate Wi-Fi Direct, encrypt file payloads end-to-end, support resumable/chunked transfers, or continue transfers in the background. These are explicit future engineering items, not capabilities implied by the new UI.

## Next engineering phase

1. Add a foreground transfer service with notification, cancellation and lifecycle-safe server ownership.
2. Add an authenticated session handshake, short-lived pairing code and encrypted transport; do not advertise current HTTP as encrypted.
3. Add Wi-Fi Direct / hotspot helper and LAN peer discovery with explicit Android permission handling.
4. Add chunked transfer with checksums, resume validation, per-file progress/speed/ETA and retry policy.
5. Add sender-side transfer state and a transfer history UI.
6. Test large files, duplicate names, malformed QR, disconnect/reconnect, background/foreground, and Android 16 permission behavior.

## Acceptance

CI build and tests must pass on this branch. Real two-device transfer, throughput, reconnect and Android 16 behavior must be verified on physical devices before those items are marked complete.
