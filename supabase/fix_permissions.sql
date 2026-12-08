-- =====================================================================
-- FIX: "permission denied for table playlists (Grant the required privileges ...)"
-- New Supabase projects do not give the API roles (anon / authenticated) access to your tables,
-- so the profile, playlists and the Owner panel all fail to load.
-- Paste this whole file into Supabase > SQL Editor and click Run. It is safe to run again.
-- (The same grants are also part of full_setup.sql.)
-- =====================================================================
grant usage on schema public to anon, authenticated;

grant select on app_config to anon, authenticated;
grant update on app_config to authenticated;

grant select, update on profiles to authenticated;
grant select on playlists, playlist_tracks to anon; -- RLS exposes only public playlists to anonymous website visitors
grant select, insert, update, delete on playlists to authenticated;
grant select, insert, delete on playlist_tracks to authenticated;

grant execute on function is_owner() to anon, authenticated;
grant execute on function is_premium(uuid) to anon, authenticated;
grant execute on function ensure_profile() to authenticated;

-- Give future tables and functions the same access
alter default privileges in schema public grant select, insert, update, delete on tables to authenticated;
alter default privileges in schema public grant execute on functions to anon, authenticated;

-- Check: you should see your own row here (role should be "owner")
select id, discord_name, discord_id, role from profiles;
