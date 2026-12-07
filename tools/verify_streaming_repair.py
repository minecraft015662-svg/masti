from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java/com/legacy/music"
audius = (SRC / "AudiusApi.kt").read_text()
models = (SRC / "Models.kt").read_text()
vm = (SRC / "AppViewModel.kt").read_text()
provider = (SRC / "MusicProvider.kt").read_text()

checks = {
    "no mutable active host": "private var host:" not in audius and "host = h" not in audius,
    "track-specific stream URL": 'streamUrl(node, item.id)' in audius and 'localAudio ?: audioUrl' in models,
    "no global stream URL reconstruction": "AudiusApi.streamUrl(id)" not in models,
    "fail-closed stream eligibility": "it.isStreamable.isExplicitTrue() && !it.isStreamGated && !it.isUnlisted" in audius,
    "API key and stream-condition restrictions excluded": "it.allowedApiKeys.isEmpty() && it.accessAuthorities.isEmpty()" in audius and "it.streamConditions is JsonNull" in audius and "it.streamConditions is JsonObject" in audius,
    "download rights independent": "downloadAllowed = item.isDownloadable" in audius,
    "stream preflight before play": "AudiusMusicProvider.resolvePlayback(selected)" in vm,
    "alternate node retry in player": "AudiusApi.resolveAlternativeStream(current, failed)" in vm,
    "provider extension contract": "interface MusicProvider" in provider,
    "embedded YouTube key removed": not (SRC / "YoutubeConfig.kt").exists(),
    "YouTube/iTunes catalog removed from app": not (SRC / "CatalogApi.kt").exists(),
}
for name, passed in checks.items():
    print(("PASS" if passed else "FAIL") + "  " + name)
if not all(checks.values()):
    raise SystemExit(1)
