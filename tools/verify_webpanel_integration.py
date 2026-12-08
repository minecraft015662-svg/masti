from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ANDROID = ROOT / "app/src/main/java/com/legacy/music"
WEB = ROOT.parent / "NOVA-MUSIC-Bot-Patch/webpanel.py"
web = WEB.read_text()
api = (ANDROID / "BotWebApi.kt").read_text()
vm = (ANDROID / "AppViewModel.kt").read_text()
hybrid = (ANDROID / "HybridSearch.kt").read_text()
audius = (ANDROID / "AudiusApi.kt").read_text()
checks = {
    "public playlist API merges Discord and Supabase": "app_rows = await supabase_public_playlists()" in web and '"source": "supabase"' in web and '"source": "discord"' in web,
    "Discord playlist banner URL is passed to Android": 'banner = str(pl.get("banner") or "")' in web and '"bg_url": banner' in web,
    "Supabase playlist cover and banner are passed to Android": '"cover_url": str(pl.get("cover_url") or "")' in web and '"bg_url": str(pl.get("bg_url") or "")' in web,
    "playlist API supports Supabase UUID and Discord share code": 're.fullmatch(r"[0-9a-f-]{36}", key)' in web and 'hit = find_public(code)' in web,
    "website exposes fresh stream resolver": 'async def api_app_resolve(request):' in web and 'web.get("/api/app/resolve", api_app_resolve)' in web,
    "Audius resolver refreshes metadata and rejects gated tracks": 'item.get("is_stream_gated") is True' in web and 'item.get("is_available") is False' in web and 'item.get("is_delete") is True' in web,
    "Jamendo resolver checks licence and audio URL": 'async def _resolve_jamendo_stream(track_id):' in web and 'by-nc' in web and 'license_url.startswith("https://")' in web,
    "Android resolves all online audio through website API": 'BotWebApi.resolveStream(track.providerId, track.id)' in hybrid and 'AudiusFreeCatalogProvider.resolvePlayback(track)' not in hybrid,
    "Android playlist feed is website-backed": 'val websiteRows = BotWebApi.publicPlaylists()' in vm,
    "Android loads both website playlist types through the API": 'id.startsWith("discord:") || id.startsWith("webpanel:")' in vm,
    "Android can request a fresh stream URL": 'suspend fun resolveStream(provider: String, trackId: String)' in api and '"/api/app/resolve"' in api,
    "failed Audius stream retry uses website resolver": 'BotWebApi.resolveAudius(track.id)' in audius,
}
for name, passed in checks.items():
    print(("PASS" if passed else "FAIL") + "  " + name)
print(f"\n{sum(checks.values())}/{len(checks)} checks passed")
if not all(checks.values()):
    raise SystemExit(1)
