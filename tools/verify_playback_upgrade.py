from pathlib import Path
root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/legacy/music"
vm = (src / "AppViewModel.kt").read_text()
recovery = (src / "RecoveryManager.kt").read_text()
service = (src / "PlaybackService.kt").read_text()
manifest = (root / "app/src/main/AndroidManifest.xml").read_text()
checks = {
    "bounded exponential retry backoff exists": "700L, 1_400L, 2_800L" in recovery,
    "network is checked before and after retry delay": "if (!isOnline()) return null" in recovery,
    "expired provider URLs are refreshed": "refresh()" in recovery and "StreamResolver.resolve(current)" in vm,
    "alternate Audius endpoint is attempted": "AudiusApi.resolveAlternativeStream(current, failedUrl)" in vm,
    "recovery is restricted to approved providers": 'setOf("audius", "jamendo")' in recovery,
    "failed playback no longer auto-advances queue": "Couldn't recover ${current.title}. Playback is paused and the queue is preserved" in vm,
    "failed queue preflight preserves requested item": "Queue preserved; retry when the provider is available" in vm,
    "playback queue checkpoint is persisted": 'putString("playback_queue"' in vm,
    "playback index and position checkpoint are persisted": 'putInt("playback_index"' in vm and 'putLong("playback_position"' in vm,
    "checkpoint restores queue and position": "restorePlaybackCheckpoint(c)" in vm and "positionMs" in vm and "setMediaItems" in vm,
    "Android Media3 background service remains": "class PlaybackService : MediaSessionService()" in service,
    "media playback foreground service permission remains": "FOREGROUND_SERVICE_MEDIA_PLAYBACK" in manifest,
}
for name, ok in checks.items():
    print(("PASS" if ok else "FAIL") + "  " + name)
print(f"\n{sum(checks.values())}/{len(checks)} playback upgrade checks passed")
if not all(checks.values()):
    raise SystemExit(1)
