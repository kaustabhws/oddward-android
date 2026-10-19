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
- `floatingtabbar/FoldingTabBar.kt` and `FoldGeometry.kt`: search-control expansion reference. In 0.3.4 one persistent header glass surface changes its actual width using the same 0.86 damping / medium-low spring, retaining the right edge while expanding leftward. Brand/Back/input fade from that progress; the keyboard opens after expansion. This replaces the earlier shared-bounds approach. The visible source circle is 36 dp with a 48 dp touch target. No player, unrelated navigation or Convx application state is copied; all imported renderer files remain unchanged.

The main header must remain outside the feed's capture, with its own sibling capture/controls: recording a glass surface into the backdrop it samples created the 0.3.2 native render-thread stack overflow. The 0.3.3 isolation fix cold-started and rendered Home/You on the I2012 device without clearing user data. The later 0.3.4 size/continuous-motion follow-up compiles, but the device disconnected before that build's UI tests could run. GPU timing and visual comparison remain pending.

Support follows the source: RenderEffect on API 31+, AGSL refraction on API 33+, and a readable fallback on older/low-RAM devices. Accessibility/reduced-transparency settings and hardware performance still need device verification and later settings wiring. The fallback is deliberately distinct from a claim of full liquid glass on unsupported hardware.

## Dock readability and input follow-up (0.2.1)

The dock adds Convx’s 0.40 light base combined with a neutral 0.55 wash (0.73 effective opacity); its selected puck uses a 0.85 wash. This is tint over the real sampled/refraction layer, with the same blur, lens, rim and depth. Other controls keep their existing tint. Ink labels meet 4.5:1 and Moss icons 3:1 against the composited darkest/brightest backgrounds in unit checks; actual GPU output still needs device inspection. Default Material touch ripples are disabled on glass controls and dock tabs, preserving the shared elastic/specular feedback without a rectangular press overlay. Expanded label height respects font scale; compact targets remain 48 dp or wider.

## License notices

The adapted Convx wrappers carry GPL-3.0 notices. The backdrop/catalog files retain their Apache-2.0 notices and upstream attribution to Kyant0 and compose-miuix-ui contributors. Full license texts are under `android/licenses/`. Oddward's derived glass wrapper and rim retain GPL-3.0 attribution. This extraction is not a relicensing grant; GPL distribution obligations or permission from the relevant rights holders must be settled before distribution.

The glass module and app compiled successfully into the debug APK on 18 October 2026 using JDK 21 and SDK 36. No GPU rendering comparison or performance test has been performed for this integration.

## Mapbox integration (0.4.0)

The native map opts into Mapbox TextureView rendering so the existing recorder can capture its pixels. Map content and Oddward glass controls stay in separate sibling slots; the persistent header stays outside feed capture. Markers use bulk native annotation groups, not per-marker glass captures. SDK wordmark and attribution remain visible above the split dock. All 28 imported renderer hashes and the read-only Convx comparison pass; GPU rendering/performance on the map still needs hardware verification.


## Pressed dock lens (0.4.4)

The import allowlist now includes two additional glass-only dependencies from Convx: `DampedDragAnimation.kt` and `backdrops/CombinedBackdrop.kt` (30 verified files; the original 28 renderer hashes are unchanged). Convx remains read-only. The dock uses the reference's 78/56 press expansion, independent axis springs, velocity-based stretch, 1.12 icon lift, progressive 10/14 dp depth lens, 0.5 dispersion, specular rim and inner shadow. The small pressed puck samples a combined page/plain-icon layer only while pressed. The captured icon row never contains the puck, any glass surface, or another recorder. Ordinary glass depth/tuning remains unchanged.

The main dock allows the selection to expand outside its capsule, while release hit-testing still requires a real destination inside the dock. Cancelled/outside gestures restore the current tab. All four icons and the separate Add pill remain. API <33/low-RAM devices retain a readable non-shader press treatment. Compilation/source checks are not proof of matching GPU output; the current press/drag rendering still needs on-device visual verification.


0.4.5 correction: omit the reference's optional whole-panel press scale. Only the selected inner lens and its icon lift respond to the press; the main four-tab capsule and separate Add pill retain fixed bounds during holding/dragging. Scroll-driven compact/expanded sizing is unchanged. The existing press/cancel regression now checks outer capsule/Add bounds during both hold and movement.


## Supplied dock video correction (0.4.6)

The 7.94-second `video_20261019_174829_edit.mp4` was decoded at 2 fps and inspected as 16 frames. The reference selection expands above/below the outer capsule, refracts a tinted copy of the icons, then settles back to a flat tint. Earlier 0.4.4/0.4.5 nested the selection inside `GlassSurface`: its imported DrawBackdropNode applies its own shape clip, so the wrapper's `clipContent=false` could not actually free the lens. The main dock is now an unclipped Box with sibling background glass, visible icons, an invisible page-only/tinted icon sample and the selection. The ineffective clip option is removed from the shared surface. The sample never captures the lens or itself; imported rendering files and Convx remain unchanged.

The press sample follows FloatingTabBarTabs: a hidden alpha-zero recording, 4 dp blur/24 dp lens over the page and tinted icons, then the existing progressive 10/14 dp selection lens, dispersion, highlight and inner shadow. Idle selection is a flat 0.1 tint, as in the reference. Position responds immediately to finger movement; selection still commits only at a valid release. The outer bar remains fixed per the founder's explicit correction, with four destinations and a separate Add pill. Platform/low-RAM guards remain. The device regression now checks actual changed pixels above the capsule, since layout-bound assertions alone missed the clipping defect. This screenshot test compiles but has not been executed on hardware.
