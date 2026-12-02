# KayX Liquid Glass UI Redesign

## Product intent
A native Android file manager with the restraint and finish of a polished system app. iOS-inspired materials are a visual language, not a web UI or a copy of another product.

## Visual rules
- Use calm neutral surfaces, one selected accent, fine separators and consistent rounded geometry.
- Reserve glass treatment for meaningful surfaces: navigation, grouped panels, tool cards and transient sheets.
- No rainbow borders, constant light sweeps, excessive glow, decorative gradients behind every item or oversized hero cards.
- Keep file rows dense and legible. File names and metadata take priority over decoration.
- Use clear hierarchy: page title, section label, primary action, then secondary metadata.
- Use the existing Light, Dark and AMOLED settings and the user's accent choice.
- Keep touch targets comfortable and preserve accessibility labels and content descriptions.

## Motion and performance
- Use short, restrained press feedback; avoid continuously animated per-card effects.
- Do not add blur/render-effect layers to scrolling lists.
- Keep file operations, storage scans and indexing in existing repositories/view models; UI changes must not move work onto the main thread.
- Prefer lazy lists for large collections and stable keys for file rows.

## Functional invariants
- Preserve all existing navigation destinations, file actions, dialogs, search, dual-pane behavior, permissions, root/Shizuku access, network storage, editors, archive/APK tools and settings.
- Do not replace native Kotlin/Compose with a web view or prototype.
- Keep the redesign isolated on `ui/liquid-glass-redesign` until CI and device smoke tests pass.

## Changed in this phase
- Reworked the shared theme palette for a quieter, more refined Light/Dark/AMOLED foundation.
- Simplified the shared GlassCard and app backdrop: static materials, subtle edge highlights and press feedback instead of an always-running light sweep.
- Since these components are shared, the treatment applies consistently across existing Compose screens without rewriting their business logic.
