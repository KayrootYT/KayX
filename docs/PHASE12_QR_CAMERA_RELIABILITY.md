# Phase 12 — Home QR scanner camera reliability

## Root cause

The Home dashboard already contained ZXing's `DecoratedBarcodeView` and called `resume()`, but the app manifest did not declare `android.permission.CAMERA` and the UI did not request runtime permission. Android 6+ / Android 16 therefore blocks camera access before a preview can start.

## Changes

- Declare the CAMERA permission and mark camera hardware optional so devices without a camera can still install KayX.
- Request camera permission only when the user opens the QR scanner.
- Show an in-dialog permission explanation, retry action, and app-settings shortcut when permission is denied.
- Start the scanner only after permission is granted.
- Pause camera preview on Activity pause/stop and when the scanner dialog is dismissed or its AndroidView is released.
- Re-check permission on Activity resume so returning from app settings updates scanner state.
- Preserve single-result QR/barcode decoding and existing clipboard-copy behavior.

## Verification

- Android CI build and unit tests.
- Android instrumentation-test compilation and APK artifact verification.
- Security scan.
- Physical Android 16 validation is still required for first-time permission grant, denial, permanently denied permission/settings recovery, background/foreground transitions, and scanning an actual QR/barcode.
