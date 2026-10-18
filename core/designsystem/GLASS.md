# Oddward shared glass

The wrapper is `src/main/java/com/oddward/core/designsystem/glass/OddwardGlass.kt`.

`GlassScene` records its background into a `GraphicsLayer` through the extracted `layerBackdrop` recorder. Glass controls are siblings, so capture never includes the sampling surface itself. `GlassSurface` samples the same window-aligned backdrop and applies saturation, blur, refraction, specular highlight, elevation shadow and the paired dark rim. It uses Convx's spring-driven press highlight and tanh-damped stretch/translation. The dock adapts Convx’s selection interaction separately from this shared material.

The shared settings match Convx's default navbar/accessory family: 3 dp blur, vibrancy 2 (2× saturation), 0.60 × 48 dp lens height, 0.69 × 48 dp lens amount, 0.8 dp highlight at 45°, 0.55 highlight alpha, 1.6 dp/0.32 dark rim, and 0.30 capture scale. All pixel effect parameters are multiplied by capture scale as in the source. The backdrop's default 24 dp shadow is shared. Oddward controls change only their geometry, tint/readability and content.

The [manifest](glass-source-manifest.json) identifies every copied rendering dependency with original and imported SHA-256 hashes. `android/tools/import_glass.py` copies the explicit 28-file allowlist and changes only package/import namespaces. It does not copy the pooled rendering optimization, navigation-transition code, demo controls, player or application state. Existing rendering-node error handling, shader checks and copyright notices remain intact.

The hand-adapted wrapper draws from:

- `Convx/app/src/main/kotlin/com/convx/music/ui/component/GlassEffect.kt`: material/effect ordering, default tuning, support guards and rim behavior.
- `Convx/app/src/main/kotlin/com/convx/music/ui/component/GlassCircleButton.kt`: elastic glass interaction, without app-specific themes or Haze branches.
- `Convx/app/src/main/kotlin/com/convx/music/ui/utils/ModifierExt.kt`: only `outerDarkRim`, preserved in `GlassRim.kt`.
- `FloatingTabBarTabs.kt` and its `DampedDragAnimation.kt`: tab-width-normalized puck movement, release-only selection, and a critically damped 1000-stiffness settle spring. Oddward checks the physical release target and cancels outside releases, while retaining all four destinations when collapsed. Convx application navigation/state is not imported.

Support follows the source: RenderEffect on API 31+, AGSL refraction on API 33+, and a readable fallback on older/low-RAM devices. Accessibility/reduced-transparency settings and hardware performance still need device verification and later settings wiring. The fallback is deliberately distinct from a claim of full liquid glass on unsupported hardware.

## Dock readability and input follow-up (0.2.1)

The dock adds Convx’s 0.40 light base combined with a neutral 0.55 wash (0.73 effective opacity); its selected puck uses a 0.85 wash. This is tint over the real sampled/refraction layer, with the same blur, lens, rim and depth. Other controls keep their existing tint. Ink labels meet 4.5:1 and Moss icons 3:1 against the composited darkest/brightest backgrounds in unit checks; actual GPU output still needs device inspection. Default Material touch ripples are disabled on glass controls and dock tabs, preserving the shared elastic/specular feedback without a rectangular press overlay. Expanded label height respects font scale; compact targets remain 48 dp or wider.

## License notices

The adapted Convx wrappers carry GPL-3.0 notices. The backdrop/catalog files retain their Apache-2.0 notices and upstream attribution to Kyant0 and compose-miuix-ui contributors. Full license texts are under `android/licenses/`. Oddward's derived glass wrapper and rim retain GPL-3.0 attribution. This extraction is not a relicensing grant; GPL distribution obligations or permission from the relevant rights holders must be settled before distribution.

The glass module and app compiled successfully into the debug APK on 18 October 2026 using JDK 21 and SDK 36. No GPU rendering comparison or performance test has been performed for this integration.
