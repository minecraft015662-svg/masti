# NOVA MUSIC search upgrade notes

## Changes
- Removed the embedded YouTube Data API key and all YouTube Data API search/chart requests.
- Reworked metadata discovery to query Apple's public iTunes Search API across IN, US, GB, KR, CA and AU storefronts in parallel; no API key or subscription is used.
- Added 15-minute positive and negative search caching, metadata deduplication, and title/artist relevance ordering.
- Kept iTunes strictly metadata-only. No preview URL is read or played.
- Preserved Audius as the only remote playback provider and retained the `is_streamable` gate before a result becomes a Track.
- Added official Apple listing links for catalog matches that do not have a matching permitted full-length Audius stream.
- Replaced the old YouTube chart dependency with Audius trending plus the existing Audius Indian discovery fallback.
- Updated README source and coverage limitations.

## Verification status
- Static source checks: no `YoutubeConfig`, YouTube Data API endpoint, `searchYoutube`, or `youtubeChart` references remain.
- Playback source check: Audius response mapping still filters `is_streamable` before creating playable Track objects.
- Live API searches and Android build were not run in this environment: outbound DNS/network access is unavailable and no Gradle executable or Gradle wrapper is present in the uploaded project. Do not treat this package as a verified release build until it is synced/built and the searches below are exercised on a networked Android device.

## Suggested live search smoke tests
- `Pal Pal Dil Ke Paas`
- `295 Sidhu Moose Wala`
- `Heeriye Arijit Singh`
- `Tum Hi Ho`
- `Kesariya`
- `Perfect Ed Sheeran`
- `Faded Alan Walker`
- Hindi-script `तुम ही हो`
- Punjabi-script `ਪਲ ਪਲ`

For each test, verify the correct title/artist appears in metadata results, unrelated tracks are not promoted, and only Audius tracks explicitly marked streamable receive Play actions. Catalog-only matches must open their official listing and must not play a preview.
