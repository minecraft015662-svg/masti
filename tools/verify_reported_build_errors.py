"""Regression checks for the Kotlin compiler errors shown in the user screenshot."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java/com/legacy/music"
audius = (SRC / "AudiusApi.kt").read_text()
app = (SRC / "NovaApp.kt").read_text()
manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text()

checks = {
    "AudiusApi imports java.util.Locale": "import java.util.Locale" in audius,
    "Locale.ROOT is used with the standard Java Locale import": "uppercase(Locale.ROOT)" in audius and "import java.util.Locale" in audius,
    "Coil MemoryCache.Builder receives the Application context": "MemoryCache.Builder(this@NovaApp)" in app,
    "Coil memory-cache percent call uses the single Double argument": ".maxSizePercent(0.20)" in app and "maxSizePercent(this@NovaApp" not in app,
    "Coil disk-cache configuration remains intact": '.directory(cacheDir.resolve("nova_artwork_cache"))' in app and ".maxSizePercent(0.035)" in app,
    "NovaApp remains registered in AndroidManifest": 'android:name=".NovaApp"' in manifest,
}

for description, passed in checks.items():
    print(("PASS" if passed else "FAIL") + "  " + description)
print(f"\n{sum(checks.values())}/{len(checks)} reported-build-error checks passed")
if not all(checks.values()):
    raise SystemExit(1)
