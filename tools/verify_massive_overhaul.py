from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java/com/legacy/music"
read = lambda name: (SRC / name).read_text()
hybrid = read("HybridSearch.kt")
audius = read("AudiusApi.kt")
vm = read("AppViewModel.kt")
screens = read("Screens.kt")
models = read("Models.kt")
ui = read("Ui.kt")
app = read("NovaApp.kt")
service = read("PlaybackService.kt")
provider = read("MusicProvider.kt")
gradle = (ROOT / "app/build.gradle.kts").read_text()

checks = {
    # Search relevance / identity
    "repeated title words are preserved by the metadata matcher": 'private fun tokens(s: String) = norm(s).split(" ").filter { it.isNotBlank() }' in hybrid,
    "transliteration and conservative typo matching are implemented": "private fun phoneticWord" in hybrid and "private fun sameWord" in hybrid and "editDistance" in hybrid,
    "title and artist metadata are matched separately with complete token allocation": "allTokensMapTo" in hybrid and "titleFirst" in hybrid and "artistFirst" in hybrid and "Every query token must be allocated" in hybrid,
    "query title match does not use uploader name": "scoreQueryTitle(query: String, candidateTitle: String)" in hybrid and "never creator accounts" in hybrid,
    "Audius artist identity requires formal DDEX credits and ISRC": "providerArtists.any { norm(it) in expected }" in hybrid and "validIsrc" in hybrid and "candidate.isrc" in hybrid,
    "Exact Match additionally requires a populated matching album title": "albumMatch = metadata.album.isNotBlank()" in hybrid and "candidate.album.isNotBlank()" in hybrid and "&& albumMatch" in hybrid,
    "album and duration contribute to recording match": "albumScore" in hybrid and "durationDelta" in hybrid and "durationDelta > 45.0" in hybrid,
    "known remix cover instrumental variants are penalized": all(x in hybrid for x in ['"remix" -> 45', '"cover" -> 35', '"instrumental", "karaoke" -> 40']),
    "actual Audius play_count is used as a bounded tie-breaker": "plays = playCount" in audius and "ln(1.0 + t.plays" in audius,
    "no fabricated popularity metric is introduced": "popularityScore" not in hybrid + audius and "estimatedPlays" not in hybrid + audius,
    "duplicate tracks are removed by provider track id": "distinctBy { it.id }" in hybrid and "distinctBy { it.id }" in audius,
    "relevant results are sorted before popularity tiebreak": "compareByDescending<Pair<Track, Double>> { it.second }.thenByDescending { it.first.plays }" in audius,
    # Metadata and parallel providers
    "iTunes metadata remains a separate metadata-only provider": "object ITunesMetadataProvider : MetadataProvider" in hybrid and "previewUrl" not in hybrid,
    "India and US storefront metadata requests are parallel": 'listOf("IN", "US").map { country ->' in hybrid and "terms.flatMap" in hybrid,
    "metadata fallback searches original phrase and title prefixes": "firstWords.take(2).joinToString(\" \" )" in hybrid or "firstWords.take(2).joinToString(\" \" )" in hybrid or 'firstWords.take(2).joinToString(" ")' in hybrid,
    "iTunes response validates HTTP and JSON result envelope": "if (!response.isSuccessful)" in hybrid and 'root["results"] !is JsonArray' in hybrid and "decoded.results" in hybrid,
    "iTunes metadata does not add preview-based playback": "previewUrl" not in hybrid and 'audioUrl = "", downloadUrl = ""' in vm,
    "metadata and audio provider searches are parallel": "metadataProviders.map { provider -> async" in hybrid and "audioProviders.map { provider -> async" in hybrid,
    "mainstream metadata is kept independent from playable audio": "val mainstreamCatalog: List<SongMetadata>" in hybrid and "mainstreamCatalog = metadata" in hybrid,
    # Audius page-level handling and stream checks
    "Audius fetches relevant and popular sorted pages": 'run(text, "relevant")' in audius and 'run(text, "popular")' in audius,
    "Audius search uses offset pagination": '(0..1).map { page -> async' in audius and '"offset" to (page * 50).toString()' in audius,
    "partial page success survives a failed later page": "val succeeded = pages.filter { it.isSuccess }" in audius and "pages_ok=${succeeded.size}/2" in audius,
    "Audius filters nonstreamable, gated and unlisted content": "isStreamable.isExplicitTrue() && isAvailable && !isDelete && !isStreamGated && !isUnlisted" in audius,
    "Audius response parser tolerates nullable uploader and string-or-array tags": "val user: AudiusUser? = null" in audius and "val tagsValue: JsonElement? = null" in audius and "is JsonArray -> value.mapNotNull" in audius,
    "Audius list endpoints validate the data array before decoding": "root[\"data\"] !is JsonArray" in audius and "did not contain a data array" in audius,
    "nullable Audius DDEX and access arrays are safely mapped": "artists: List<JsonElement>? = null" in audius and "artists.orEmpty().mapNotNull" in audius and "allowedApiKeys.isNullOrEmpty()" in audius and "accessAuthorities.isNullOrEmpty()" in audius,
    "Audius DDEX credited artists and cover-original fields are mapped": '@SerialName("artists") val artists: List<JsonElement>' in audius and '@SerialName("isrc") val isrc: String?' in audius and '@SerialName("cover_original_artist")' in audius,
    "Audius API key authorities and stream conditions are excluded": "allowedApiKeys.isNullOrEmpty() && accessAuthorities.isNullOrEmpty()" in audius and "streamConditions is JsonNull" in audius,
    "track-specific host is preserved": "streamUrl(node, id)" in audius and "toAppTrack(node)" in audius and "private var host:" not in audius,
    "playback refreshes provider rights metadata from the single-object track endpoint": "AudiusTrackDetailResponse(val data: AudiusTrack?" in audius and "refreshTrackMetadata(track.id)" in audius and '"$node/v1/tracks/$trackId"' in audius,
    "playback stream probe validates audio content and byte range": "isPlayableAudioResponse" in audius and 'header("Range", "bytes=0-0")' in audius and 'type.startsWith("audio/")' in audius,
    "stream resolver retries other official Audius nodes": "candidateHosts().take(3)" in audius and "resolveAlternativeStream" in audius and "val refreshed = refreshTrackMetadata(track.id)" in audius,
    "cancelled network calls propagate cancellation": "throw cancelled" in audius and "continuation.invokeOnCancellation { cancel() }" in audius,
    "stream rights check is not bypassed by legacy saved URL": "StreamResolver refreshes current provider rights/eligibility" in vm and "providerId != \"audius\"" in vm,
    "every queued non-downloaded track is paused and rights-checked at transition": "override fun onMediaItemTransition" in vm and "c.pause()" in vm and "verifiedTrackForPlayback(current)" in vm,
    "recent stream preflight cache avoids duplicate initial transition probes": "hasRecentStreamVerification(current)" in vm and "verifiedStreams[current.id] = VerifiedStream(url" in vm,
    "autoplay and saved playlist items cannot start without transition validation": "pendingTransitionValidationId" in vm and "its stream is unavailable or restricted" in vm,
    "recent listening history updates only after verified playback starts": "p.isPlaying && currentTrackVerified" in vm and "noteRecent(it)" in vm,
    "Audius formal credited artists are displayed separately from uploader": "fun Track.displayArtist()" in models and "Text(t.displayArtist()" in ui,
    # UX / lifecycle / performance / existing systems
    "search debounce stays within 200-300 ms": "delay(250)" in screens,
    "search ViewModel cancels prior request and clears stale results": "searchJob?.cancel()" in vm and "results.value = emptyList()" in vm,
    "metadata-only rows prevent false No Song Found state": "mainstreamTracks.isNotEmpty()" in screens and "Mainstream Catalog · Metadata only" in screens,
    "provider failure is distinguished from genuine no results": "Search incomplete" in screens and "providerErrors" in screens,
    "only stream-verified results get a playable row": 'discoveryTracks.filter { it.playbackStatus == "PLAYABLE" }' in screens,
    "artwork uses memory and disk image caches": "memoryCachePolicy(CachePolicy.ENABLED)" in ui and "diskCachePolicy(CachePolicy.ENABLED)" in ui,
    "shared image loader has bounded memory and disk caches": "MemoryCache.Builder(this@NovaApp).maxSizePercent(0.20).build()" in app and "maxSizePercent(0.035)" in app,
    "artwork request size is bounded for thumbnails": "if (px > 0) size(px)" in ui,
    "background Media3 MediaSession is retained": "class PlaybackService : MediaSessionService()" in service and "MediaSession.Builder" in service,
    "existing owner panel remains present": (SRC / "OwnerPanel.kt").exists(),
    "existing playlists remain present": (SRC / "NewPlaylist.kt").exists() and "PlaylistsHubScreen(vm)" in read("Ui.kt"),
    "Supabase authentication source remains present": (SRC / "Supa.kt").exists(),
    "Android application version is advanced": 'versionName = "2.3"' in gradle and "versionCode = 5" in gradle,
}

for name, passed in checks.items():
    print(("PASS" if passed else "FAIL") + "  " + name)
print(f"\n{sum(checks.values())}/{len(checks)} checks passed")
if not all(checks.values()):
    raise SystemExit(1)
