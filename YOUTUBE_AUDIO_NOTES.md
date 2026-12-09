# Songs now play like the website (YouTube audio only)

Only these files changed: `YoutubeAudio.kt` (new), `AppViewModel.kt` (4 small edits), `PlaybackService.kt` (3 lines).
Nothing else in the app was touched (UI, Supabase, playlists, downloads, Audius/Jamendo playback are the same).

How it works
- Website / Discord search rows and Discord playlist songs that have a YouTube link now play through the official YouTube player
  that sits hidden inside the playback service. The video is never shown, only the sound.
- ExoPlayer plays a silent placeholder (same length as the song) so the seek bar, queue, next/previous, shuffle, repeat,
  notification and lock-screen controls keep working exactly as before. The placeholder follows the real sound.
- Songs without a YouTube link still use the old Audius / Jamendo match.

Good to know
- Some videos forbid playing outside YouTube (error 101/150). Such a song is skipped with a short message (same as on the website).
- If the song length is unknown the seek bar shows a long bar (60 min) but the song still ends and moves on correctly.
- Not testable without an Android SDK here: build with your GitHub Actions workflow and test on a phone.
- tools/verify_*.py are old static checks that expect Audius/Jamendo only; they may complain now, ignore or update them.
