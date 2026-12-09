# NOVA MUSIC — Playback Upgrade Report

## Scope
This patch upgrades the supplied Android source project in place. It does not create a replacement application and does not remove existing screens, account flows, playlists, owner panel, search providers, or the existing Media3 service.

## Implemented in this patch

- Added `RecoveryManager` with bounded exponential retry delays (700 ms, 1.4 s, 2.8 s).
- Recovery checks connectivity before and after each wait, refreshes the provider-authorized URL through the existing NOVA webpanel resolver, and then tries the existing Audius alternate-node resolver where applicable.
- Recovery accepts only fresh HTTPS URLs and only the existing approved Audius/Jamendo providers.
- A failed playback attempt no longer silently advances to the next song. The current item and queue are retained, playback is paused after bounded recovery fails, and the user receives an explanatory message.
- A failed queued-item rights preflight also preserves the selected item and queue instead of silently deleting it.
- Added a playback checkpoint using the existing preferences store: queue, current index, position, and whether playback was active are saved from the existing player tick.
- On reconnect to Media3, the last queue and position are restored. Online streams remain paused until the user resumes, allowing the existing transition-time rights/URL validation to refresh stale stream URLs. A previously playing downloaded file can resume automatically.
- Added `tools/verify_playback_upgrade.py` for static regression checks.

## Existing functionality confirmed in source

- Jetpack Compose Android UI.
- Media3 ExoPlayer and MediaSessionService background playback.
- Existing MediaSession notification/transport integration.
- Existing queue, shuffle, repeat, seek, previous/next controls, and autoplay.
- Existing Audius and Jamendo authorized playback adapters and NOVA webpanel URL resolver.
- Existing iTunes metadata-only search provider; Apple preview URLs are not used as playable audio.
- Existing offline download store and downloaded-file playback path.
- Existing lyrics, playlists, public playlists, authentication, and owner panel modules remain in the project.

## Static verification

- Playback upgrade checks: 12/12 passed.
- Streaming repair checks: 29/29 passed.
- Existing overhaul checks: 52/52 passed.
- Search fix checks: 27/27 passed.
- Song matcher contract checks: 23/23 passed.
- Reported build-error checks: 6/6 passed.

These are source-level/static checks. They are not a substitute for an Android build or real device audio testing.

## Not implemented / needs more project or provider support

- Next-five-item audio preloading: not implemented. The current project holds queue metadata in Media3, but it does not yet use Media3's dedicated preload manager to prebuffer five upcoming audio sources.
- True gapless playback: not verified or guaranteed for all provider streams; depends on source encoding, Media3 renderer behavior, and stream continuity.
- Adaptive quality selection and user-facing quality presets: not implemented because the currently approved provider adapters do not expose a common set of selectable quality variants.
- Network-adaptive buffer tuning and a dedicated stalled-stream watchdog: not implemented in this patch.
- Offline downloads remain governed by the existing provider download-permission checks; no new provider rights were added.
- Desktop/Mac playback: no desktop source project was present in the uploaded archive, so this patch only modifies Android.
- Backend source: the ZIP did not include `webpanel.py` or the bot/backend repository. Existing Android calls to `/api/app/resolve`, `/api/app/match`, search, and playlist endpoints were preserved, not modified.

## Build and device test status

A Gradle build and Android device playback test could not be run in this environment: the supplied project has no Gradle wrapper and this environment has no installed Gradle/Android SDK. Build and audio-device behavior must be verified in Android Studio or the existing GitHub Actions workflow before release.

## Security note

The uploaded source contains Lavalink node credentials embedded in the Android client configuration. Anything shipped in an APK can be extracted. Rotate those node passwords and move privileged Lavalink access behind your backend; do not ship replacement private passwords or service credentials in the Android app.
