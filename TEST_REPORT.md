# NOVA MUSIC streaming repair – verification report

Date: 2026-12-07

## Passed in this environment

The source-level verification script `python tools/verify_streaming_repair.py` passed all 11 checks:

- No mutable global active host remains.
- Track stream URLs are constructed with the host that returned that track.
- Track playback URLs are not reconstructed from shared host state.
- Stream eligibility fails closed when `is_streamable` is absent/false.
- Stream-gated, unlisted, access-authority, API-key-limited, and non-empty stream-condition tracks are excluded.
- Download permission is taken from `is_downloadable`, not inferred from stream permission.
- A selected stream is probed before playback.
- Media3 playback errors retry alternate official Audius nodes before normal queue recovery.
- A provider interface and Audius adapter exist.
- Embedded YouTube API key source has been removed.
- Apple/iTunes and YouTube catalog dependencies have been removed from the app source.

Python syntax validation for the verification script also passed.

## Not verified here

| Requested test | Result |
|---|---|
| Live search: Pal Pal | Not run – no outbound network in build environment |
| Live search: Kalyani | Not run – no outbound network in build environment |
| Live search: 295 | Not run – no outbound network in build environment |
| Hindi / Punjabi / English live search | Not run – no outbound network in build environment |
| Audible playback of a specific Audius track | Not run – no networked Android device/emulator |
| Background playback / notification / audio focus | Not run on device |
| Track switching / seek / shuffle / repeat | Not run on device |
| Deleted and gated track behavior | Source filtering and error handling reviewed; live cases not run |
| Android Gradle build / APK | Not run – Gradle and Android SDK are not installed in this environment |

No track is reported as successfully played because no real audio playback test was possible. Search results vary with current Audius uploads and creator settings. Commercial recordings may correctly be absent when no eligible public Audius upload exists.

## Build

Open `masti-main` in Android Studio and run `assembleDebug`, or push the project to GitHub and run the included **Build Nova Music APK** workflow. The workflow now allows a compile-test APK with placeholder Supabase values when repository secrets are absent. Discord login, profiles, and cloud playlists still require the actual existing Supabase URL and anon key.
