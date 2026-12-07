# NOVA MUSIC – Hybrid Search Architecture Report

## Implemented in source

- Restored the Apple iTunes Search API as a metadata-only provider. It maps title, artist, album, artwork, duration, release date and genre. It intentionally does not deserialize or use `previewUrl` / `previewURL`.
- Added `MusicSearchManager`, `MetadataProvider`, `FreeCatalogProvider`, `SongMatcher`, `TrackRightsVerifier`, `StreamResolver`, `SearchCache`, and `MusicRepository` in `HybridSearch.kt`.
- Searches iTunes metadata and Audius audio candidates concurrently.
- Added three-page Audius retrieval (offsets 0, 50 and 100; 50 per page) for each search variant, and retained per-track Audius host URLs.
- Maps Audius `remix_of` and `license`; rejects gated, unlisted, non-streamable, API-key-restricted and access-authority-restricted tracks. NonCommercial license identifiers are not enabled.
- Added explicit statuses and categories. Metadata-only records have empty audio URLs and cannot enter the playable queue.
- Strictly avoids treating Audius `user.name` as proof of the original singer. Because the currently mapped Audius response has uploader identity rather than a verified performer identity, the exact-match category intentionally remains empty until a provider exposes a trustworthy performer credit. Similar title matches remain Discovery Results.
- Added provider/result/title/duration/stream/rejection diagnostics through Android logcat tag `NovaSearch`.
- Updated the existing Search screen with the three result group labels without redesigning its overall layout. Only stream-preflighted tracks appear as playable discovery rows.
- Preserved the existing Media3 queue, playback service, playlists, accounts and background playback code.

## Static verification

`python tools/verify_streaming_repair.py` — all 21 source checks pass.

These checks validate source structure and policy guards only. They are not Android instrumentation tests and do not prove a provider has a particular recording.

## Mandatory six-query test status

| Query | iTunes metadata request | Audius live search | Exact original verified | Audible playback |
|---|---|---|---|---|
| Pal Pal Dil Ke Paas | Not run in app | Not run | Not verified | Not tested |
| Kalyani | Not run in app | Not run | Not verified | Not tested |
| 295 | Not run in app | Not run | Not verified | Not tested |
| Heeriye | Not run in app | Not run | Not verified | Not tested |
| Tum Hi Ho | Not run in app | Not run | Not verified | Not tested |
| Kesariya | Not run in app | Not run | Not verified | Not tested |

## Build / APK status

No APK is included. This environment has no Android SDK or Gradle executable/wrapper, and no network-connected Android device or emulator. Consequently a Gradle build, live catalog test, and audible playback test could not be performed. The source archive is not a release-certified APK. Build and test in Android Studio or a networked CI runner before distribution.

## Important catalogue/identity limitations

- iTunes is metadata discovery only; Apple promotional previews are not used as playback.
- Audius is the only currently approved full-track provider. Internet Archive is not enabled because individual rights cannot be verified generically by this implementation.
- Audius `isStreamable` and access flags establish the provider's API availability/creator opt-in path; they do not independently prove the uploader is the performer of a commercial recording. This is why the app does not call such a result an Original or an Exact Match.
- Search metadata from iTunes is not merged into an Audius track as if it proved that the audio file is the same master recording. Matching title alone is insufficient.
