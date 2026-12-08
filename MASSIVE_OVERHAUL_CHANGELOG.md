# NOVA MUSIC — Massive Search, Playback & Performance Overhaul

## Baseline preserved

This is an update to the existing Android Kotlin application, not a replacement project. The work retains Jetpack Compose navigation and screens, Supabase authentication/data access, local preferences and saved lists, playlist flows, owner panel, Media3 ExoPlayer/MediaSession background service, queue controls, lyrics integration, sleep timer, downloads and current visual theme. No new paid dependency or catalog subscription was added.

## Search and identity

- iTunes Search API remains a metadata-only provider. Search calls request song records from the India and US storefronts, try the original query and selected title prefixes in parallel, validate HTTP and JSON envelopes, parse title/artist/album/artwork/duration/release metadata, and never import an Apple preview URL into playback.
- Audius search uses `relevant` and `popular` sorts, two 50-result pages per sort, independent page error handling, deduplication and a small set of conservative spelling/transliteration variants.
- The metadata matcher preserves repeated words (`Pal Pal` is not reduced to `Pal`), keeps title and performer tokens separate, and rejects cases where artist tokens would otherwise compensate for a missing title token.
- iTunes catalog order is used as a relevance tie-breaker; no popularity values are fabricated. Audius `play_count` is a real provider field and is used only as a bounded tie-breaker after title/version relevance.
- Audius `user.name` is treated as the uploader, never as proof of the singer. Formal DDEX artist credits are used when present, including multi-artist credits.
- Known remix, cover, instrumental, karaoke and stem records cannot be promoted to Original. `Original`/Exact Match requires exact title, formal artist credit, valid ISRC, matching album name and a duration within 15 seconds, plus a permitted and reachable stream.
- Audius TrackResponse does not expose a reliable album title on every track. Where the app cannot independently resolve an album record, the audio candidate remains Discovery; it is not silently assigned the Apple album name.
- Search results are grouped into Exact Match, Mainstream Catalog (metadata-only) and Discovery Results. Only stream-preflighted `PLAYABLE` rows receive active Play actions.

## Playback and rights

- Audius response eligibility is fail-closed: streaming must be explicitly enabled; gated, unlisted, unavailable, deleted, API-key-restricted, access-authority-restricted and conditional streams are excluded.
- Each track retains the exact Audius node that supplied its metadata; no mutable global stream host is used.
- Every fresh playback attempt refreshes the single-track provider metadata and permissions, then probes the stream with a byte-range request. Alternative official nodes are tried on probe failure or Media3 playback error.
- Saved playlist tracks, autoplay items and other queued non-downloaded tracks are paused at Media3 item transitions and checked before playback continues. The currently verified item is cached briefly to avoid repeating its just-completed probe. Listening history is updated only after a verified track actually enters playback.
- Offline local files continue to use the existing downloaded-file path. Apple metadata records and legacy preview IDs do not become audio sources.

## Performance and presentation

- Search input is debounced at 250 ms. New queries cancel previous requests and clear old query-bound rows; the ViewModel ignores results after cancellation.
- Metadata and audio provider searches run concurrently. Audius pages are independent so one failed later page does not erase a successful earlier page.
- Search cache namespace was advanced to avoid stale pre-fix ranking data; empty and provider-error results are not cached.
- Existing Coil image loading uses a bounded memory cache (20% of app memory), a disk cache (3.5% of app cache budget), image request sizing for Apple artwork and a short crossfade. Artwork remains independent of audio readiness.
- The existing premium dark/purple/blue Compose UI is preserved and integrated with the clearer search categories and playability state. This source update does not add a separate macOS client or a brand-new set of screens.
- Android app version advanced to 2.3 (versionCode 5).

## Important limitations

- Only Audius is currently registered as a free full-track provider. iTunes is metadata discovery only. No other catalog was added without a confirmed licence fit for NOVA MUSIC's intended use.
- A large portion of Audius creator uploads do not contain complete DDEX artist, ISRC and album evidence. They therefore remain Unverified/Discovery. Exact Match can legitimately be empty even when an Apple metadata match exists.
- Audius popularity is only known within the Audius catalog; iTunes does not provide a public popularity score in its Search API response used here.
- The app currently targets Android. There is no macOS project or responsive desktop build in the inspected source tree.

## Follow-up build-error correction (8 Dec 2026)

- Fixed the missing `java.util.Locale` import used by Audius version-label normalization.
- Corrected Coil memory-cache initialization to `MemoryCache.Builder(applicationContext).maxSizePercent(0.20)`.
- Preserved existing image disk cache and GIF decoder configuration.
- Added `tools/verify_reported_build_errors.py` and `BUILD_ERROR_FIX_REPORT.md` for repeatable source checks.
