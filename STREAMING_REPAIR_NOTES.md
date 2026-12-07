# NOVA MUSIC – Audius streaming repair

## What changed

- Removed the embedded YouTube API key and the YouTube/iTunes metadata search and chart dependency from the active search/discovery path. Search now uses Audius' own public read-only catalog only; Apple Music links are not used as playable results.
- Removed the mutable global active Audius host. Every search request uses its own immutable candidate host and every returned track stores the exact host-specific stream URL that came from that request.
- Discovery node lists are cached independently for ten minutes. API calls have connection/read/call timeouts, connection retry, HTTP status checks, and fail over to other official Audius discovery nodes.
- Track results are fail-closed: `is_streamable` must explicitly be true; stream-gated, unlisted, API-key-restricted, and access-authority-restricted tracks are excluded. Download permission is read separately from `is_downloadable` and is not inferred from stream permission.
- Before starting a selected online track, NOVA probes the Audius stream endpoint using a one-byte HTTP Range request. If the selected node is unavailable, it probes other official Audius nodes. A Media3 playback error gets up to two alternative-node retries before the existing queue skip/autoplay recovery runs.
- `Track.playUrl()` now uses the exact URL attached to that track (or its downloaded local file); it never reconstructs a URL using another request's host.
- Added a small `MusicProvider` contract and an Audius adapter for future sources. No additional provider is enabled because no other free source was verified to grant the intended direct in-app playback rights.
- Preserved the Compose UI, account/backend code, playlists, Media3 service/session, notifications, queue, shuffle, repeat, and download store.

## Rights and availability

A track is eligible only when Audius explicitly reports it as API-streamable and does not mark it gated or restricted. This is not a blanket commercial redistribution licence. The app streams from Audius' official endpoint and retains creator attribution metadata. A missing result means the requested commercial recording is not currently discoverable as an eligible public Audius stream; it does not mean the song does not exist elsewhere.

Audius creator controls document that creators can disallow streaming through the API. Gated releases may require authorization and are excluded from this no-key public player.

## Tests and limitations

Static source checks are included in `tools/verify_streaming_repair.py`. This environment does not contain Gradle, an Android SDK, a Gradle wrapper, or outbound network access, so an Android APK build and live Audius/audio-device playback tests could not be run here. The project already includes a GitHub Actions workflow (`.github/workflows/build-apk.yml`) for a Gradle 8.9 debug build and APK artifact. The Supabase URL and anon key in `Config.kt` are placeholders; account/cloud features require the project's existing Supabase credentials in the build environment.

## Manual device smoke test

On an online Android device, test searches `Pal Pal`, `Kalyani`, `295`, `Hindi`, `Punjabi`, and `Perfect`. For each returned track, start playback and verify the Media3 notification, background playback, seek, next/previous, shuffle, repeat, and queue. Test a known Audius public track, then a deleted or gated track; the latter must not be returned as playable. Search coverage depends on what creators have uploaded to Audius, so commercial label songs such as `295` or `Perfect` may legitimately have no eligible Audius copy.
