from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java/com/legacy/music"
audius = (SRC / "AudiusApi.kt").read_text()
models = (SRC / "Models.kt").read_text()
vm = (SRC / "AppViewModel.kt").read_text()
provider = (SRC / "MusicProvider.kt").read_text()
hybrid = (SRC / "HybridSearch.kt").read_text()
ui = (SRC / "Screens.kt").read_text()

checks = {
    "no mutable active host": "private var host:" not in audius and "host = h" not in audius,
    "track-specific stream URL": 'streamUrl(node, id)' in audius and 'toAppTrack(node)' in audius and 'localAudio ?: audioUrl' in models,
    "no global stream URL reconstruction": "AudiusApi.streamUrl(id)" not in models,
    "fail-closed stream eligibility": "isStreamable.isExplicitTrue() && isAvailable && !isDelete && !isStreamGated && !isUnlisted" in audius,
    "API key and stream-condition restrictions excluded": "allowedApiKeys.isNullOrEmpty() && accessAuthorities.isNullOrEmpty()" in audius and "streamConditions is JsonNull" in audius and "streamConditions is JsonObject" in audius,
    "Audius pagination across two 50-result offsets": "(0..1).map { page ->" in audius and '"offset" to (page * 50).toString()' in audius,
    "remix relationship mapped": 'SerialName("remix_of")' in audius and 'item.remixOf' in audius,
    "creator license mapped and noncommercial restrictions rejected": 'val license: String? = null' in audius and 'noncommercial_license_not_approved' in hybrid,
    "download rights independent": "downloadAllowed = isDownloadable" in audius,
    "rights-gated stream preflight before play": "verifiedTrackForPlayback(requestedQueue[selectedIndex])" in vm and "StreamResolver.resolve(current)" in vm,
    "alternate node retry in player": "AudiusApi.resolveAlternativeStream(current, failed)" in vm,
    "provider extension contract": "interface MusicProvider" in provider,
    "Audius response parsing tolerates null user and variable tag representations": "val user: AudiusUser? = null" in audius and "val tagsValue: JsonElement? = null" in audius and "is JsonArray -> value.mapNotNull" in audius,
    "malformed HTTP 200 data envelopes are rejected": "root[\"data\"] !is JsonArray" in audius and "did not contain a data array" in audius,
    "legacy saved tracks refresh the single-object rights response before playback": "AudiusTrackDetailResponse(val data: AudiusTrack?" in audius and "refreshTrackMetadata(track.id)" in audius,
    "alternate retries refresh current provider restrictions": "val refreshed = refreshTrackMetadata(track.id)" in audius and "if (!TrackRightsVerifier.canAttemptAudius(refreshed))" in audius,
    "iTunes metadata-only provider restored": "object ITunesMetadataProvider : MetadataProvider" in hybrid,
    "iTunes preview URLs never modelled": "previewUrl" not in hybrid and "previewURL" not in hybrid,
    "provider manager parallelizes independent providers": "metadataProviders.map { provider -> async" in hybrid and "audioProviders.map { provider -> async" in hybrid,
    "strict performer identity uses DDEX artist credits rather than uploader name": "Audius user.name is the uploader account" in hybrid and "providerArtists.any { norm(it) in expected }" in hybrid and "validIsrc" in hybrid,
    "explicit playback statuses and categories": all(x in hybrid for x in ["PLAYABLE", "METADATA_ONLY", "RESTRICTED", "UNAVAILABLE", "UNVERIFIED", "EXACT_MATCH", "DISCOVERY", "MAINSTREAM_CATALOG"]),
    "metadata tracks have no audio URL": 'audioUrl = "", downloadUrl = ""' in vm,
    "metadata-only catalog UI is non-playable": 'Mainstream Catalog · Metadata only' in ui and 'METADATA_ONLY · $audioStatus' in ui and 'audioUrl = ""' in vm,
    "search diagnostics include provider result counts": 'providerCounts' in hybrid and 'NovaSearch' in hybrid,
    "embedded YouTube key removed": not (SRC / "YoutubeConfig.kt").exists(),
    "discovery rejects candidates without title relationship": "metadataScore >= 30" in hybrid and "titleOnlyScore >= 55" in hybrid and "reason=title_not_matched" in hybrid,
    "uploader accounts are not presented as verified singers": 'SectionHeader("Audius creators"' in ui and 'Text("Creator account"' in ui,
    "five destination navigation includes playlists": '"Playlists"' in (SRC / "Ui.kt").read_text() and "PlaylistsHubScreen(vm)" in (SRC / "Ui.kt").read_text(),
    "playlist destination preserves create and liked-songs actions": 'open(Overlay.NewPlaylist)' in ui and 'open(Overlay.Liked)' in ui,
}
for name, passed in checks.items():
    print(("PASS" if passed else "FAIL") + "  " + name)
print(f"\n{sum(checks.values())}/{len(checks)} checks passed")
if not all(checks.values()):
    raise SystemExit(1)
