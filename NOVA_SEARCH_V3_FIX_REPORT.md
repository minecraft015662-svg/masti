# NOVA MUSIC – Search V3 Source Repair

## Root-cause findings

The existing search path had three independent defects that could produce the reported empty state:

1. `ITunesMetadataProvider.search()` was declared `suspend` but called blocking OkHttp `execute()` directly. `MusicSearchManager.search()` is invoked from `viewModelScope` (normally `Dispatchers.Main`), so Android can throw `NetworkOnMainThreadException`. The manager caught the exception, logged only a short warning, and continued as though the metadata provider had returned no records.
2. When metadata discovery failed, the matching loop discarded every Audius candidate because it required a non-null iTunes metadata match before it could surface a title-related discovery candidate.
3. The Search screen's `hasAny` calculation counted playable tracks, artists and albums, but omitted the Mainstream Catalog metadata-only rows. Thus the empty-state message could be rendered even when iTunes metadata rows existed below it.

There was also a cache defect: despite its comment, the manager wrote empty and partial-error results to the three-minute cache. The same query could therefore keep showing a transient failure after the provider recovered.

## Source changes

- Moved the entire iTunes request and JSON parsing path to `Dispatchers.IO`.
- Replaced the blocking iTunes HTTP call with a cancellable OkHttp callback bridge. Cancelling the previous search cancels the associated HTTP call.
- Kept the official `https://itunes.apple.com/search` endpoint and URL-encoded query parameter construction. Requests specify `term`, `entity=song`, `media=music`, `country=IN`, and `limit=50`.
- Added a US storefront retry only when the India storefront responds successfully with zero songs.
- Added response-shape checks: HTTP status, non-empty JSON body, JSON object, `results` array, decoded result count and parsed item count.
- Made optional Apple fields nullable to tolerate missing or explicit-null metadata instead of rejecting the complete response.
- Validate song records before mapping; map title, artist, collection/album, artwork, duration, release date and genre. The preview URL is neither parsed nor used.
- Bumped the hybrid cache namespace from `v2` to `v3`, and stopped caching empty results or any response containing a provider error.
- Preserve provider error types in state and show an incomplete/provider-unavailable message rather than pretending a provider failure means no songs exist.
- Keep strong title-only Audius results in Discovery when iTunes metadata is temporarily unavailable; they cannot become Exact Match and uploader names are never treated as singer proof.
- Filter unrelated candidates before stream preflight and limit stream probes to the top 30 relevant candidates.
- Clear old query rows as input changes and protect the new query from older request results.
- Count metadata-only Mainstream Catalog records in the UI's `hasAny` predicate, so they suppress the false "No songs found" empty state. Display the duration and `METADATA_ONLY` status without a Play action.

## Verification performed

- `tools/verify_search_fix.py`: **27/27 source-contract checks passed**.
- `tools/verify_streaming_repair.py`: **25/25 existing streaming/UI regression checks passed** after updating one assertion to reflect the revised title-query fallback.
- The cancellable coroutine/OkHttp callback bridge pattern was syntax-checked in an isolated Kotlin compilation against the local kotlinx-coroutines runtime.
- ZIP integrity was checked after packaging.

## Not verified in this environment

- The live Apple endpoint could not be queried from the container: DNS resolution for `itunes.apple.com` failed. A web open of the exact endpoint was also unavailable. Therefore, no live result count or actual metadata row for the six requested song examples is claimed.
- Android Gradle build and APK generation were not run. This environment has no Android SDK, no Gradle executable and no Gradle wrapper in the project.
- No Android device/emulator was available for UI, authentication or audio playback tests.

The source fix addresses the identified code defects, but this archive is not represented as a built or device-tested APK. Live metadata results and app compilation remain release gates.
