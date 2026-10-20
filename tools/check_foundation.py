"""Read-only source/resource checks; deliberately never invokes Gradle or a device."""
from hashlib import sha256
import json
from pathlib import Path
import re
import tomllib
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
REPO = ROOT.parent


def balanced_kotlin(text, path):
    # Ignore nested comments and Kotlin strings before checking delimiters.
    stack = []
    i = 0
    while i < len(text):
        if text.startswith("//", i):
            i = text.find("\n", i)
            if i == -1:
                break
        elif text.startswith("/*", i):
            depth = 1
            i += 2
            while depth and i < len(text):
                if text.startswith("/*", i):
                    depth += 1
                    i += 2
                elif text.startswith("*/", i):
                    depth -= 1
                    i += 2
                else:
                    i += 1
            assert depth == 0, f"Unclosed comment: {path}"
        elif text.startswith('"""', i):
            end = text.find('"""', i + 3)
            assert end != -1, f"Unclosed raw string: {path}"
            i = end + 3
        elif text[i] in ('"', "'"):
            quote = text[i]
            i += 1
            while i < len(text) and text[i] != quote:
                i += 2 if text[i] == "\\" else 1
            assert i < len(text), f"Unclosed string: {path}"
            i += 1
        else:
            char = text[i]
            if char in "({[":
                stack.append(char)
            elif char in ")}]":
                assert stack and stack.pop() == {")": "(", "}": "{", "]": "["}[char], f"Bad delimiter: {path}:{i}"
            i += 1
    assert not stack, f"Unclosed delimiter: {path}"


def main():
    def source_files(pattern):
        return [p for p in ROOT.rglob(pattern) if not {"build", ".gradle", ".idea", ".kotlin"}.intersection(p.relative_to(ROOT).parts)]

    xml_files = source_files("*.xml")
    for path in xml_files:
        ET.parse(path)
    versions = tomllib.loads((ROOT / "gradle/libs.versions.toml").read_text())
    for item in list(versions["libraries"].values()) + list(versions["plugins"].values()):
        if isinstance(item.get("version"), dict):
            assert item["version"]["ref"] in versions["versions"]
    strings = [node for path in (ROOT / "app/src/main/res/values").glob("*.xml")
               for node in ET.parse(path).getroot() if node.tag in {"string", "plurals"}]
    names = [node.attrib["name"] for node in strings]
    assert len(names) == len(set(names)), "Duplicate string resource"
    drawable_names = {p.stem for p in ROOT.rglob("res/drawable*/*") if p.is_file()}
    drawable_files = [p for p in ROOT.rglob("res/drawable*/*") if p.is_file() and "build" not in p.relative_to(ROOT).parts]
    font_names = {p.stem for p in ROOT.rglob("res/font/*") if p.is_file()}
    sources = source_files("*.kt") + source_files("*.kts")
    for path in sources:
        text = path.read_text(encoding="utf-8")
        balanced_kotlin(text, path)
        assert not re.search(r"^(?:import|package) com\.convx", text, re.M), path
        for name in re.findall(r"\bR\.string\.(\w+)", text):
            assert name in names, f"Missing string {name}: {path}"
        for name in re.findall(r"\b(?:DesignR|R)\.drawable\.(\w+)", text):
            assert name in drawable_names, f"Missing drawable {name}: {path}"
        # Compose painters cannot inflate launcher wrappers, selectors or layer lists.
        for name in re.findall(r"\bpainterResource\(\s*(?:id\s*=\s*)?(?:DesignR|R)\.drawable\.(\w+)", text):
            for drawable in (p for p in drawable_files if p.stem == name):
                assert (drawable.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp"} or
                        (drawable.suffix == ".xml" and ET.parse(drawable).getroot().tag == "vector")), \
                    f"Unsupported Compose painter drawable {drawable}: {path}"
        for name in re.findall(r"\bR\.font\.(\w+)", text):
            assert name in font_names, f"Missing font {name}: {path}"
    manifest = json.loads((ROOT / "core/designsystem/glass-source-manifest.json").read_text())
    assert len(manifest) == 30
    compare_source = (REPO / "Convx").is_dir()
    for record in manifest:
        source = REPO / record["source"]
        target = ROOT / Path(record["target"]).relative_to("android")
        assert sha256(target.read_bytes()).hexdigest() == record["target_sha256"], f"Imported renderer changed: {target}"
        if compare_source:
            assert sha256(source.read_bytes()).hexdigest() == record["source_sha256"], f"Convx changed: {source}"
            expected = source.read_text(encoding="utf-8").replace(
                "com.convx.music.ui.component.backdrop", "com.oddward.core.designsystem.glass.backdrop")
            assert target.read_text(encoding="utf-8") == expected, f"Unexpected extraction edit: {target}"
    upstream_fixtures = REPO / "backend/contracts/fixtures"
    if upstream_fixtures.is_dir():
        for fixture in (ROOT / "contracts/fixtures").glob("*.json"):
            assert json.loads(fixture.read_text(encoding="utf-8")) == json.loads(
                (upstream_fixtures / fixture.name).read_text(encoding="utf-8")), f"Contract fixture drift: {fixture.name}"
    assets = json.loads((ROOT / "reference-assets.json").read_text())
    for record in assets:
        assert sha256((ROOT / record["path"]).read_bytes()).hexdigest() == record["sha256"], record["path"]
    with zipfile.ZipFile(ROOT / "gradle/wrapper/gradle-wrapper.jar") as wrapper:
        assert "org/gradle/wrapper/GradleWrapperMain.class" in wrapper.namelist()
    app_manifest = ET.parse(ROOT / "app/src/main/AndroidManifest.xml")
    android = "{http://schemas.android.com/apk/res/android}"
    application = app_manifest.find("application")
    assert application.attrib[android + "allowBackup"] == "false"
    assert application.attrib[android + "usesCleartextTraffic"] == "false"
    # Mapbox Compose omits this native plugin: its force-unwrapping getter crashes during map preload.
    map_screen = (ROOT / "app/src/main/java/com/oddward/app/discovery/MapScreen.kt").read_text(encoding="utf-8")
    assert "import com.mapbox.maps.plugin.attribution.attribution" not in map_screen, "Register/access attribution explicitly in Compose maps"
    assert "Plugin.MAPBOX_ATTRIBUTION_PLUGIN_ID" not in map_screen, "Use Compose AttributionControl, not native attribution registration"
    assert {p.attrib[android + "name"] for p in app_manifest.findall("uses-permission")} == {"android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE", "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_FINE_LOCATION"}
    print(f"Passed static checks: {len(sources)} Kotlin/build files, {len(xml_files)} XML files, "
          f"{len(assets)} downloaded assets, 30 verified imported glass hashes.")
    print("Convx source comparison: " + ("passed" if compare_source else "not present; bundled hashes verified"))
    print("Static checker only; run Gradle tests and lint separately.")


if __name__ == "__main__":
    balanced_kotlin('fun f() { val x = "["; /* nested /* [ */ ] */ }', "self-check")
    try:
        balanced_kotlin("fun f(]", "negative self-check")
        raise RuntimeError("Delimiter checker accepted invalid source")
    except AssertionError:
        pass
    main()
