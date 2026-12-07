# NOVA MUSIC — UI/UX Upgrade Report

## Project inspection

Inspected the complete checked-in Android source tree (Compose screens, ViewModel, Media3 player/service, Audius and hybrid search, Supabase authentication/data access, playlist flows, owner panel, resources, Gradle configuration and CI workflow).

The project already had a substantial dark cinematic visual system: animated login backdrop, glass-style login card, gradient accents, staggered content entrances, animated bottom navigation, mini-player, full-screen artwork player, queue/lyrics, playlist cover treatments, and owner/settings screens. Replacing those screens wholesale would risk breaking working authentication, persistence and Media3 integration. This update extends the existing Compose design language rather than replacing the app architecture.

## UI changes made

- Expanded bottom navigation to five destinations: Home, Search, Library, Playlists and Profile.
- Added a dedicated Playlists hub with a collection-focused header, Liked Songs shortcut, Create Playlist shortcut, private/public playlist listings, empty/loading states and animated card entrances.
- Kept the existing Library destination for downloads, liked songs and the user's saved playlists.
- Updated Home's “Your playlists” shortcut to open the new Playlists destination.
- Updated the Search header profile shortcut to target the new Profile destination.
- Changed Audius account presentation from “Artist” to “Audius creators” / “Creator account”; Audius uploader names are not evidence of the singer.
- Tightened Discovery Results so a candidate without at least a title relationship to iTunes metadata is excluded rather than displayed as a search match.

## Preserved systems

- Existing Supabase Discord authentication and session handling.
- Existing profile/account and owner panel flows.
- Existing local persistence, playlist operations and Supabase data models.
- Existing Media3 PlaybackService, MediaSession, queue, shuffle/repeat, lyrics, mini-player, background playback and recovery logic.
- Existing home/search/library/profile settings and theme choices.

## Authentication note

The inspected source supports Discord OAuth through Supabase. No email/password or Google provider flow was present in the current app. This UI update does not invent or simulate additional authentication methods.
