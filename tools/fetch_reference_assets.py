"""Fetch the approved concept's artwork/fonts and official Gradle launcher files."""
from concurrent.futures import ThreadPoolExecutor
from hashlib import sha256
import json
from pathlib import Path
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
DRAWABLE = "app/src/main/res/drawable-nodpi"
FONTS = "core/designsystem/src/main/res/font"
FILES = {
    f"{DRAWABLE}/welcome_door.jpg": "https://images.unsplash.com/photo-1778159311048-f336b5995472?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=85&w=1000",
    f"{DRAWABLE}/listening_stair.jpg": "https://images.unsplash.com/photo-1550611344-9603469a9e9a?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=85&w=750",
    f"{DRAWABLE}/signin_stair.jpg": "https://images.unsplash.com/photo-1601629736795-3da639aa9f23?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=85&w=1000",
    f"{DRAWABLE}/blue_door.jpg": "https://images.unsplash.com/photo-1759304428406-43c0259251b1?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=85&w=400",
    f"{DRAWABLE}/courtyard.jpg": "https://images.unsplash.com/photo-1774253143625-e0a18652e8db?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=85&w=400",
    f"{DRAWABLE}/observatory.jpg": "https://images.unsplash.com/photo-1602110721731-48a2a06b212b?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=85&w=400",
    f"{DRAWABLE}/interest_architecture.jpg": "https://images.unsplash.com/photo-1615892438475-694629f05c7b?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=80&w=600",
    f"{DRAWABLE}/interest_histories.jpg": "https://images.unsplash.com/photo-1790090511965-736351a10ef8?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=80&w=600",
    f"{DRAWABLE}/interest_museums.jpg": "https://images.unsplash.com/photo-1646921305696-8448b037c33a?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=80&w=600",
    f"{DRAWABLE}/interest_nature.jpg": "https://images.unsplash.com/photo-1731955133426-b9e532e5c016?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=80&w=600",
    f"{DRAWABLE}/interest_art.jpg": "https://images.unsplash.com/photo-1571446390594-87abc6667406?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=80&w=600",
    f"{DRAWABLE}/interest_engineering.jpg": "https://images.unsplash.com/photo-1593062037896-764e9f52029e?crop=entropy&cs=tinysrgb&fit=crop&fm=jpg&q=80&w=600",
    f"{FONTS}/fraunces.ttf": "https://raw.githubusercontent.com/google/fonts/main/ofl/fraunces/Fraunces%5BSOFT,WONK,opsz,wght%5D.ttf",
    f"{FONTS}/fraunces_italic.ttf": "https://raw.githubusercontent.com/google/fonts/main/ofl/fraunces/Fraunces-Italic%5BSOFT,WONK,opsz,wght%5D.ttf",
    f"{FONTS}/manrope.ttf": "https://raw.githubusercontent.com/google/fonts/main/ofl/manrope/Manrope%5Bwght%5D.ttf",
    "licenses/Fraunces-OFL.txt": "https://raw.githubusercontent.com/google/fonts/main/ofl/fraunces/OFL.txt",
    "licenses/Manrope-OFL.txt": "https://raw.githubusercontent.com/google/fonts/main/ofl/manrope/OFL.txt",
    "licenses/Apache-2.0.txt": "https://www.apache.org/licenses/LICENSE-2.0.txt",
    "licenses/GPL-3.0.txt": "https://www.gnu.org/licenses/gpl-3.0.txt",
    "gradlew": "https://raw.githubusercontent.com/gradle/gradle/v8.13.0/gradlew",
    "gradlew.bat": "https://raw.githubusercontent.com/gradle/gradle/v8.13.0/gradlew.bat",
    "gradle/wrapper/gradle-wrapper.jar": "https://raw.githubusercontent.com/gradle/gradle/v8.13.0/gradle/wrapper/gradle-wrapper.jar",
}

def fetch(item):
    name, url = item
    data = urlopen(Request(url, headers={"User-Agent": "Oddward-asset-setup"}), timeout=35).read()
    assert data, name
    if name.endswith(".jpg"):
        assert data.startswith(b"\xff\xd8"), f"Not a JPEG: {name}"
    if name.endswith(".ttf"):
        assert data[:4] in (b"\x00\x01\x00\x00", b"OTTO"), f"Not a font: {name}"
    target = ROOT / name
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(data)
    return {"path": name, "url": url, "sha256": sha256(data).hexdigest()}

if __name__ == "__main__":
    with ThreadPoolExecutor(max_workers=6) as pool:
        records = list(pool.map(fetch, FILES.items()))
    (ROOT / "reference-assets.json").write_text(json.dumps(records, indent=2) + "\n", encoding="utf-8")
    print(f"Fetched and checked {len(records)} assets. No Gradle command executed.")
