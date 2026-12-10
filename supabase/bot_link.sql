-- Nova Music <-> bot link. Run ONCE in Supabase > SQL Editor.
--
-- The bot (appbridge.py) reads the PUBLIC playlists of the app with the app's anon key, so the bot websites
-- can show them with an "App" label. Row Level Security stays on: the existing "playlist read" policies only
-- let an anonymous caller see rows where is_public = true (and the songs of those playlists). Private
-- playlists, profiles, premium data etc. are NOT readable with this grant.
--
-- To undo:  revoke select on public.playlists, public.playlist_tracks from anon;

grant select on public.playlists to anon;
grant select on public.playlist_tracks to anon;
