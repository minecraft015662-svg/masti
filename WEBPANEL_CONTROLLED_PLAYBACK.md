# NOVA MUSIC 2.5 — Webpanel-controlled playlists and playback

## What changed

- Android public playlists now come from the NOVA website API. The website combines public Discord playlists and public Supabase app playlists.
- Playlist API responses include cover and banner/background URLs. Discord playlist banners are exposed only while the owner remains Premium, matching the existing website rule.
- The playlist-song API accepts either a Discord share code or a public Supabase playlist UUID.
- Android online playback asks `webpanel.py` for a fresh stream URL through `/api/app/resolve`.
- Audius stream resolution refreshes track metadata, rejects gated/unavailable/deleted/unlisted/non-streamable tracks, and probes a byte range before returning a URL.
- Jamendo resolution refreshes the track record, requires a stream URL and a Creative Commons licence URL, rejects non-commercial licences, and probes the audio URL.
- Failed Audius playback retries through the same website resolver.
- Existing Compose UI, artwork components, banners, ExoPlayer/Media3 player, queue, background service, login, and owner panel are retained.

## Bot host setup

Deploy the updated `webpanel.py` in the same bot process and keep the website domain configured in Android `BotWebApi.BASE`.

Environment variables:

```env
SUPABASE_URL=https://YOUR_PROJECT.supabase.co
SUPABASE_PUBLISHABLE_KEY=YOUR_PUBLISHABLE_KEY
JAMENDO_CLIENT_ID=YOUR_JAMENDO_CLIENT_ID
```

The Supabase publishable/anon key is read-only and must be protected by existing RLS policies. Do not use a service-role key. `JAMENDO_CLIENT_ID` is optional if Jamendo is not used.

Restart the bot after replacing `webpanel.py`.

## API routes

- `GET /api/app/public-playlists` — merged public Discord + Supabase playlist feed.
- `GET /api/app/playlist/{share-code-or-uuid}` — public playlist songs.
- `GET /api/app/search?q=...` — website/Lavalink search metadata.
- `GET /api/app/resolve?provider=audius&id=...` — fresh Audius stream resolution.
- `GET /api/app/resolve?provider=jamendo&id=jamendo_...` — fresh Jamendo stream resolution.

## Verification

- Python syntax check: passed (`py_compile`).
- Android source verification scripts: all four scripts passed (52/52, 6/6, 27/27, 29/29, and the new webpanel integration check 12/12).
- An Android APK was not built in this environment because an Android SDK/Gradle wrapper was not available. Run a Gradle sync/build in Android Studio and test against the deployed website before release.

## Playback limitations

The backend can only resolve tracks that the provider exposes for authorized streaming. It does not bypass subscription walls, DRM, creator restrictions, gated tracks, or copyright controls. A missing authorized source remains unavailable.

## Update: everything driven by webpanel.py (playlists, banners, playback)

- `WebpanelConfig.URL` (WebpanelConfig.kt) is the single place for your webpanel domain.
- `GET /api/app/playlist/{code-or-uuid}` now also returns `playlist` (name, cover_url, bg_url, official...) with absolute image URLs, and every song has `provider` / `track_id` / `playable`.
- Public app (Supabase) playlists: songs keep their real Audius/Jamendo ids, so tapping Play resolves a fresh stream through `/api/app/resolve` (this was the bug: they were wrongly treated as metadata-only).
- Discord playlists: new `GET /api/app/match?title=&artist=&duration=` finds a licensed Audius/Jamendo copy and returns a fresh stream. The app uses it for single taps and for "Play / Shuffle" (first song starts fast, the rest is queued in the background).
- PlaylistScreen refreshes cover + banner from the webpanel every time it is opened.
- Songs that only exist on YouTube / Spotify / SoundCloud and have no licensed copy on Audius/Jamendo cannot be streamed in the app (the webpanel does not extract audio from those services).
