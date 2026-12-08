# NOVA MUSIC ↔ Discord website integration

## What changed
- Android public playlists now combine Supabase public playlists with public Discord-bot playlists from `https://music.sarthak.bond`.
- Discord playlists are marked `Discord` in the app and show the Discord display name as owner.
- Android search includes the same Lavalink results returned by the website search API.
- Website search/playlist URLs are metadata only in Android. The app never feeds YouTube/SoundCloud page URLs directly to ExoPlayer. When a user taps a Discord result, the app searches its approved Audius catalog for an exact-title, close-duration candidate and runs the existing stream-rights/reachability checks. If no approved stream is found, it explains that playback is unavailable.
- Public playlists created in Android are listed on the website under the owner label `App`.

## Supabase setup
1. In Supabase SQL Editor, run the updated `supabase/fix_permissions.sql` (or the complete `supabase/full_setup.sql` on a fresh project).
2. The added `anon` SELECT grants are still constrained by the existing RLS policies: anonymous users can only read public playlists and their tracks.
3. The Android app has the supplied project URL and publishable key in `Config.kt`. A publishable key is intended for client-side use; do not place a `service_role` key in the app.

## Bot deployment
1. Replace the bot's existing `webpanel.py` with the supplied patched `webpanel.py`.
2. Add these environment variables to the bot host (not to a public repository):
   - `SUPABASE_URL=https://vfikyrhxkcbsonlwvlrm.supabase.co`
   - `SUPABASE_PUBLISHABLE_KEY=<the Supabase publishable key>`
3. Restart the bot. The website reads app-created public playlists through Supabase's anon role and RLS; no service-role key is needed.
4. Keep the website on HTTPS (`https://music.sarthak.bond`). The supplied `http://` address currently redirects to HTTPS.

## Playback limitation
The Discord website's YouTube/SoundCloud search returns web catalog entries, not a licensed direct audio stream for Android. The Android player therefore plays only a matching track that is available from the app's approved Audius source and passes its existing stream verification. Some website results may appear but not have an authorized Android stream.

## Discord login
The existing Android redirect remains `legacymusic://login`. Configure the same redirect in Supabase Auth URL settings and the Discord OAuth provider as already required by the project.
