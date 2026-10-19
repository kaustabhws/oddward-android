"""Import only the reviewed glass dependency chain. Never writes to Convx."""
from hashlib import sha256
import json
from pathlib import Path

ANDROID = Path(__file__).resolve().parents[1]
ROOT = ANDROID.parent
SOURCE = ROOT / "Convx/app/src/main/kotlin/com/convx/music/ui/component"
TARGET = ANDROID / "core/designsystem/src/main/java/com/oddward/core/designsystem/glass"
FILES = [
    "Backdrop.kt", "BackdropEffectScope.kt", "DrawBackdropModifier.kt", "Platform.kt",
    "RuntimeShader.kt", "RuntimeShaderCache.kt",
    "backdrops/LayerBackdrop.kt", "backdrops/LayerBackdropModifier.kt", "backdrops/CombinedBackdrop.kt",
    "effects/Blur.kt", "effects/ColorFilter.kt", "effects/Lens.kt", "effects/RenderEffect.kt",
    "highlight/Highlight.kt", "highlight/HighlightStyle.kt", "highlight/HighlightModifier.kt",
    "shadow/Shadow.kt", "shadow/ShadowModifier.kt", "shadow/InnerShadow.kt", "shadow/InnerShadowModifier.kt",
    "internal/ShapeProvider.kt", "internal/Shaders.kt", "internal/RenderEffect.kt",
    "internal/Paint.kt", "internal/Outline.kt", "internal/LayerRecorder.kt", "internal/InverseLayerScope.kt",
    "catalog/utils/InteractiveHighlight.kt", "catalog/utils/DragGestureInspector.kt", "catalog/utils/DampedDragAnimation.kt",
]

def main():
    records = []
    for name in FILES:
        source = SOURCE / "backdrop" / name
        original = source.read_bytes()
        text = original.decode("utf-8").replace(
            "com.convx.music.ui.component.backdrop",
            "com.oddward.core.designsystem.glass.backdrop",
        )
        assert "import com.convx" not in text, source
        target = TARGET / "backdrop" / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding="utf-8", newline="\n")
        assert source.read_bytes() == original
        records.append({
            "source": source.relative_to(ROOT).as_posix(),
            "target": "android/" + target.relative_to(ANDROID).as_posix(),
            "source_sha256": sha256(original).hexdigest(),
            "target_sha256": sha256(target.read_bytes()).hexdigest(),
            "changes": "Package/import namespace only; original notices preserved.",
        })
    manifest = ANDROID / "core/designsystem/glass-source-manifest.json"
    manifest.write_text(json.dumps(records, indent=2) + "\n", encoding="utf-8")
    print(f"Imported {len(records)} reviewed glass files; Convx unchanged.")

if __name__ == "__main__":
    main()
