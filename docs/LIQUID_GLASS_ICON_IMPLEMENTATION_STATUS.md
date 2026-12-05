## Photorealistic Liquid Glass icon system

- [x] Preserve existing Compose Icon3D as fast path.
- [x] Add isolated Filament PBR viewport.
- [x] Bundle local glTF transmission/IOR/volume material.
- [x] Bundle local studio HDR environment source.
- [x] Add Clear and Gradient preview backings.
- [x] Integrate live preview into Theme Studio.
- [ ] Run CI build, unit tests, security scan and release/minification checks.
- [ ] Validate GPU compatibility and lifecycle on a physical Android device.

The live 3D renderer is intentionally limited to Theme Studio. Dense icon grids remain on the lightweight Compose path. PR #86's Home preview is not restored.
