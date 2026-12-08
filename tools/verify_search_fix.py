from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java/com/legacy/music"
hybrid = (SRC / "HybridSearch.kt").read_text()
vm = (SRC / "AppViewModel.kt").read_text()
ui = (SRC / "Screens.kt").read_text()
models = (SRC / "Models.kt").read_text()
audius = (SRC / "AudiusApi.kt").read_text()

checks = {
    "iTunes search endpoint restored": '"https://itunes.apple.com/search"' in hybrid,
    "iTunes request sends term parameter": '.addQueryParameter("term", query)' in hybrid,
    "iTunes requests song entities": '.addQueryParameter("entity", "song")' in hybrid,
    "iTunes requests music media": '.addQueryParameter("media", "music")' in hybrid,
    "iTunes searches India and US storefronts in parallel": 'listOf("IN", "US").map { country ->' in hybrid,
    "iTunes retries title prefixes for title-plus-artist queries": 'firstWords.take(2).joinToString(" ")' in hybrid and 'firstWords.first()' in hybrid,
    "blocking HTTP work is dispatched to IO": 'withContext(Dispatchers.IO)' in hybrid and 'private suspend fun searchCountry' in hybrid,
    "search HTTP call is cancellable": 'private suspend fun Call.awaitResponse()' in hybrid and 'continuation.invokeOnCancellation {\n            cancel()' in hybrid and 'import kotlinx.coroutines.isActive' in hybrid,
    "non-2xx HTTP responses are errors": 'if (!response.isSuccessful) throw IOException("iTunes metadata HTTP' in hybrid,
    "HTTP 200 JSON root and results array are validated": 'root["results"] !is JsonArray' in hybrid,
    "resultCount and parsed item count are checked": 'decoded.resultCount' in hybrid and 'items.isEmpty()' in hybrid,
    "nullable API fields are tolerated": 'val trackTimeMillis: Long? = null' in hybrid and 'val artworkUrl100: String? = null' in hybrid,
    "song records require id title and artist": 'it.trackId != null && it.trackId > 0L' in hybrid and '!it.trackName.isNullOrBlank() && !it.artistName.isNullOrBlank()' in hybrid,
    "Apple previews are not used or modelled": 'previewUrl' not in hybrid and 'previewURL' not in hybrid,
    "iTunes metadata cannot create playable URL": 'providerId = "itunes-metadata"' in vm and 'audioUrl = "", downloadUrl = ""' in vm,
    "search cache namespace invalidated for new ranking": 'hybrid:v5:' in hybrid,
    "empty and partial-error results are not cached": 'providerErrors.isEmpty() && (metadata.isNotEmpty() || audio.isNotEmpty())' in hybrid,
    "provider failures are retained for diagnostics": 'val providerErrors = buildMap' in hybrid and 'searchProviderErrors.value = hybrid.providerErrors' in vm,
    "performer identity requires a formal provider artist credit and valid ISRC": "providerArtists.any { norm(it) in expected }" in hybrid and "validIsrc" in hybrid and "candidate.isrc" in hybrid,
    "unrelated audio titles are filtered before stream preflight": 'val relevantCandidates = audio.mapNotNull' in hybrid and 'metadataScore >= 30' in hybrid and 'queryScore >= 55' in hybrid and 'reason=title_not_matched' in hybrid,
    "new searches clear stale rows": 'results.value = emptyList()' in vm and 'activeQuery = query' in vm,
    "same active query does not duplicate calls": 'searchJob?.isActive == true' in vm,
    "mainstream metadata rows count as search results": 'mainstreamTracks.isNotEmpty()' in ui and 'val hasAny = results.isNotEmpty()' in ui,
    "provider errors have distinct UI state": 'Search incomplete' in ui and 'providerErrors' in ui,
    "metadata-only catalog section is visibly non-playable": 'Mainstream Catalog · Metadata only' in ui and 'This catalog row is metadata only' in ui,
    "Audius API does not acquire iTunes preview URLs": 'previewUrl' not in audius,
    "legacy saved Track model remains backward compatible": 'val metadataId: String = ""' in models,
}

for name, passed in checks.items():
    print(("PASS" if passed else "FAIL") + "  " + name)

print(f"\n{sum(checks.values())}/{len(checks)} checks passed")
if not all(checks.values()):
    raise SystemExit(1)
