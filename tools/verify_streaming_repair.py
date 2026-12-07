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
    "track-specific stream URL": 'streamUrl(node, item.id)' in audius and 'localAudio ?: audioUrl' in models,
    "no global stream URL reconstruction": "AudiusApi.streamUrl(id)" not in models,
    "fail-closed stream eligibility": "it.isStreamable.isExplicitTrue() && !it.isStreamGated && !it.isUnlisted" in audius,
    "API key and stream-condition restrictions excluded": "it.allowedApiKeys.isEmpty() && it.accessAuthorities.isEmpty()" in audius and "it.streamConditions is JsonNull" in audius and "it.streamConditions is JsonObject" in audius,
    "Audius pagination across three offsets": "(0..2).map { page ->" in audius and '"offset" to (page * 50).toString()' in audius,
    "remix relationship mapped": 'SerialName("remix_of")' in audius and 'item.remixOf' in audius,
    "creator license mapped and noncommercial restrictions rejected": 'val license: String? = null' in audius and 'noncommercial_license_not_approved' in hybrid,
    "download rights independent": "downloadAllowed = item.isDownloadable" in audius,
    "stream preflight before play": "AudiusMusicProvider.resolvePlayback(selected)" in vm,
    "alternate node retry in player": "AudiusApi.resolveAlternativeStream(current, failed)" in vm,
    "provider extension contract": "interface MusicProvider" in provider,
    "iTunes metadata-only provider restored": "object ITunesMetadataProvider : MetadataProvider" in hybrid,
    "iTunes preview URLs never modelled": "previewUrl" not in hybrid and "previewURL" not in hybrid,
    "provider manager parallelizes independent providers": "metadataProviders.map { provider -> async" in hybrid and "audioProviders.map { provider -> async" in hybrid,
    "strict performer identity does not equate uploader": "Audius user.name is the uploader/creator account" in hybrid and "fun hasVerifiedArtistIdentity(metadata: SongMetadata, candidate: Track): Boolean = false" in hybrid,
    "explicit playback statuses and categories": all(x in hybrid for x in ["PLAYABLE", "METADATA_ONLY", "RESTRICTED", "UNAVAILABLE", "UNVERIFIED", "EXACT_MATCH", "DISCOVERY", "MAINSTREAM_CATALOG"]),
    "metadata tracks have no audio URL": 'audioUrl = "", downloadUrl = ""' in vm,
    "metadata-only catalog UI is non-playable": 'Mainstream Catalog · Metadata only' in ui and 'METADATA_ONLY · No authorized free stream found' in ui,
    "search diagnostics include provider result counts": 'providerCounts' in hybrid and 'NovaSearch' in hybrid,
    "embedded YouTube key removed": not (SRC / "YoutubeConfig.kt").exists(),
    "discovery rejects candidates without title relationship": "metadataScore >= 30" in hybrid and "queryScore >= 45" in hybrid and "reason=title_not_matched" in hybrid,
    "uploader accounts are not presented as verified singers": 'SectionHeader("Audius creators"' in ui and 'Text("Creator account"' in ui,
    "five destination navigation includes playlists": '"Playlists"' in (SRC / "Ui.kt").read_text() and "PlaylistsHubScreen(vm)" in (SRC / "Ui.kt").read_text(),
    "playlist destination preserves create and liked-songs actions": 'open(Overlay.NewPlaylist)' in ui and 'open(Overlay.Liked)' in ui,
}
for name, passed in checks.items():
    print(("PASS" if passed else "FAIL") + "  " + name)
print(f"\n{sum(checks.values())}/{len(checks)} checks passed")
if not all(checks.values()):
    raise SystemExit(1)
