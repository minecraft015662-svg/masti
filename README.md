# Nova Music (Android)

## Features
- Discord login (Supabase Auth)
- **Full-length songs** streamed from Audius (no 30-second previews, no API key, no ads)
- Premium: download songs and listen offline, public playlists
- Free: streaming and 1 private playlist (the owner can change the limit)
- Owner panel: give or remove premium, ban/unban users, maintenance mode, announcement, downloads on/off, free playlist limit, Official playlist tick
- Search: shows trending songs, genre cards and your recent searches before you type; live search while typing; Play all / Shuffle
- Player: synced lyrics (lrclib.net, no key) that follow the song, Play next / Add to queue, remove songs from the queue, glowing album art
- Owner panel: user stats, filters (All / Premium / Free / Banned), Premium +7 days / +30 days / +1 year
- New playlist screen with name, cover photo and background photo upload (photos are stored in the Supabase `covers` bucket, created by `full_setup.sql`)
- Profile badges: the owner gets a blue tick, Premium users get a green ring around their profile photo
- Seek bar in the mini player and full player: tap or drag to go forward / back in the song
- Faster: heard songs are cached on the device (300 MB), the Home feed opens instantly from the last visit, images are decoded at the size they are shown
- Offline mode: a "You are offline" banner, the Home tab switches to your downloaded songs, Search finds downloaded songs, songs that are not downloaded are skipped
- Downloaded songs play from the phone (fixed: local files are now read by the player's file data source)
- You tab: stats (plays this week / in total, liked, downloads, top artist), vibration feedback switch, downloads storage used
- **Only eligible full streams**: no 30-second metadata previews or external Apple Music redirects are used. Tracks must be explicitly streamable through Audius' public API.
- **Home and the Search landing show Indian songs only** (Hindi, Punjabi, Bollywood, desi hip hop, Bhojpuri, Haryanvi, Tamil, Telugu ...). Songs from other countries show up only when you type a search for them
- **Autoplay**: follows the song that is playing: same artist first, then Audius related tracks, then same genre/tags and language (never a random mix; downloaded songs when offline) are added, so the next song starts by itself. Switch it on/off in the full player or in the You tab
- **Full player**: the playing cover is in the middle and the previous / next song's cover peeks in from the sides. Swipe the cover left / right (or tap a side cover) to change the song. An "Up next" card shows the next song, and the glow and background take the main colour of the cover
- **Nova Music logo** on every main screen (Home, Search, Library, You, Login) and as the app icon
- Mini player: swipe it left / right to change the song
- Home: "Quick picks" grid for one-tap playing
- Smooth animations: animated screen transitions, bouncy press feedback, staggered list entrances, loading skeletons, equalizer bars on the playing song, animated mini player and full player

- **Smarter Audius-only search**: exact title matches rank first, Hindi/Punjabi script transliteration and spelling variants are supported, duplicates are merged, and unrelated results are filtered. Commercial catalog metadata is not presented as a playable track.
- **Verified Audius playback**: selected tracks are checked with an HTTP byte-range probe before playback. The exact discovery host is stored per track; failed streams can retry other official Audius nodes before the existing queue recovery runs.
- **Creator restrictions respected**: only tracks explicitly marked API-streamable and not gated, unlisted, or API-key/access-authority restricted are shown as stream candidates. Download permission is separately controlled by Audius' downloadable flag.

## Setup (10 minutes)
1. Create a project at https://supabase.com.
2. Open the SQL Editor, paste the whole `supabase/full_setup.sql` and click Run.
   (You can re-run it at any time. It also repairs profiles and playlists on an existing project.)
3. In the Discord Developer Portal (discord.com/developers/applications) create a New Application, then go to OAuth2:
   - Redirect URL: `https://<project>.supabase.co/auth/v1/callback`
   - Copy the Client ID and Client Secret.
4. Supabase > Authentication > Providers > Discord: enable it and paste the Client ID / Secret.
   Authentication > URL Configuration > Redirect URLs: add `legacymusic://login`
5. Fill in the two values in `app/src/main/java/com/legacy/music/Config.kt` (Supabase URL and anon key),
   or add them as GitHub secrets `SUPABASE_URL` and `SUPABASE_ANON_KEY` for the GitHub Actions build.
6. Open the folder in Android Studio, sync Gradle and Run (or run the "Build Nova Music APK" GitHub workflow).
7. The owner is the Discord ID `1538531002148986992` (set automatically, nobody else can become owner).
8. In Supabase > Authentication > Providers, disable the Email provider so only Discord login is possible.

## Troubleshooting
- **"permission denied for table playlists (Grant the required privileges...)"**: new Supabase projects don't give the
  API roles access to your tables. Run `supabase/fix_permissions.sql` (or the updated `supabase/full_setup.sql`, which now
  contains the same GRANT lines) in the SQL Editor, then open the You tab and tap Refresh. This also fixes
  "Couldn't load your profile" and the missing Owner panel.
- **"Couldn't load your profile"**: run `supabase/full_setup.sql` again, open the You tab and tap Refresh.
- **Playlists are empty or can't be created**: same fix. The script creates your missing profile row,
  which playlists depend on.
- **A song doesn't play**: the app skips to the next song automatically. Audius tracks are uploaded by
  independent artists, so a few may be unavailable.

## Notes
- Premium checks and playlist rules are enforced in the database.
- Download and maintenance checks happen inside the app, so a modified (rooted) app could bypass them.
- Audius tracks belong to their artists. If you plan to sell Premium, check Audius's terms and the artists' rights.
- This project was not compile-tested in the editing environment. If Gradle reports an error, send it over.

Made by Sarthak34

## Website-controlled streaming and playlists (2.5 integration patch)

- The Android app uses the NOVA website `webpanel.py` as its public playlist and online playback-resolution backend.
- Public Discord and Supabase playlists are returned from `/api/app/public-playlists`; playlist songs are returned from `/api/app/playlist/<share-code-or-uuid>`.
- Playlist cover and banner URLs are supplied by the website API and used by the existing Compose artwork/banner UI.
- Audius and Jamendo online audio URLs are freshly resolved through `/api/app/resolve`; the Android player does not rely on stale saved online URLs.
- The bot host must run the updated `webpanel.py`; `BotWebApi.BASE` in `BotWebApi.kt` must match the live website domain.
- Set `SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`, and (if using Jamendo) `JAMENDO_CLIENT_ID` on the bot host. Never use a service-role key in this public read-only API.

See [STREAMING_REPAIR_NOTES.md](STREAMING_REPAIR_NOTES.md) for provider eligibility rules and device smoke tests. Restricted or unavailable recordings remain unavailable; the backend does not bypass rights controls.

## Version 2.3 — search, playback and performance hardening

- iTunes Search API metadata is searched independently in IN/US storefronts; it provides identity and artwork only, never playback.
- Audius searches relevant and popular pages with offset pagination. Artist identity is based on formal DDEX credits when provided, not the uploader profile.
- Exact Match is intentionally conservative: exact title, credited artist, ISRC, matching album name, duration, non-cover/version metadata and an authorized reachable stream are required. Many Audius uploads do not expose an album title, so they remain Discovery rather than being incorrectly labelled Original.
- Non-downloaded queue/autoplay tracks are rights-refreshed and stream-probed when they become current; failed or restricted items are skipped with an explanation.
- Search cache namespace, cancellation, diagnostics and artwork memory/disk caching were updated. The existing Compose UI and Media3 background service remain in place.

See [MASSIVE_OVERHAUL_CHANGELOG.md](MASSIVE_OVERHAUL_CHANGELOG.md) and [MASSIVE_OVERHAUL_TEST_REPORT.md](MASSIVE_OVERHAUL_TEST_REPORT.md) for details and verification limits. No APK is included because an Android SDK/Gradle build was unavailable in the editing environment.
