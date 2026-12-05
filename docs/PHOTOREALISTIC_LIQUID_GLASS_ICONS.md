# KayX Photorealistic Liquid Glass Icon System

## Approved direction
- Photorealistic crystal glass.
- Hybrid rendering: Filament PBR for a focused interactive preview; existing native Compose Icon3D remains the fast path for dense grids.
- Both clear/transparent and premium gradient backings.
- Preserve Kotlin + Jetpack Compose, semantic icon mappings, navigation, file operations, and theme persistence.

## Architecture
1. Home, Tools, Storage and file-list surfaces keep the lightweight Compose Icon3D renderer. Never create one Filament scene per tile or row.
2. Theme Studio hosts one opt-in Filament viewport for material previews.
3. The viewport loads a local glTF 2.0 crystal housing with KHR_materials_transmission, KHR_materials_ior and KHR_materials_volume, plus a local Radiance HDR studio environment.
4. Semantic glyphs remain Compose vectors layered over the glass housing. This preserves meaning, accessibility and callbacks independently of rendering.
5. Clear mode uses a translucent render target and keeps the HDR environment for reflections while disabling its skybox; gradient mode composes a theme-accent gradient behind the same transparent scene. Existing Light/Dark/AMOLED palette remains authoritative.

## Validation gates
- Build, unit tests, release/minification, startup and Theme Studio lifecycle.
- Confirm no Filament initialization in scrolling grids.
- Physical-device GPU compatibility, visual quality, thermals and frame pacing remain required before merge.
- This branch is separate from PR #86 and does not restore its Home-screen preview.
