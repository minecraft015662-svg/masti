-- =====================================================================
-- NOVA MUSIC - complete setup / repair script
-- Supabase > SQL Editor > paste everything > Run.
-- It is safe to run again and again (on a new project OR on your existing one).
-- It fixes: "Profile couldn't be loaded" and "playlists not showing / can't be created".
-- =====================================================================

-- ---------- Tables ----------
create table if not exists profiles (
  id uuid primary key references auth.users on delete cascade,
  discord_name text,
  avatar_url text,
  role text not null default 'user' check (role in ('user','owner')),
  premium_until timestamptz,
  banned boolean not null default false,
  created_at timestamptz not null default now()
);
alter table profiles add column if not exists discord_id text;

create table if not exists app_config (
  id int primary key default 1 check (id = 1),
  maintenance boolean not null default false,
  announcement text not null default '',
  downloads_enabled boolean not null default true,
  free_playlist_limit int not null default 1
);
insert into app_config (id) values (1) on conflict (id) do nothing;

create table if not exists playlists (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references profiles(id) on delete cascade,
  owner_name text not null default '',
  name text not null,
  is_public boolean not null default false,
  created_at timestamptz not null default now()
);
alter table playlists add column if not exists cover_url text not null default '';
alter table playlists add column if not exists bg_url text not null default '';
alter table playlists add column if not exists official boolean not null default false;
alter table playlists add column if not exists owner_verified boolean not null default false;

create table if not exists playlist_tracks (
  playlist_id uuid not null references playlists(id) on delete cascade,
  track_id text not null,
  title text not null,
  artist text not null,
  image text not null default '',
  audio_url text not null default '',
  download_url text not null default '',
  download_allowed boolean not null default false,
  added_at timestamptz not null default now(),
  primary key (playlist_id, track_id)
);

-- ---------- Helper functions ----------
create or replace function is_owner() returns boolean
language sql security definer stable set search_path = public as $$
  select exists (select 1 from profiles where id = auth.uid() and role = 'owner')
$$;

create or replace function is_premium(uid uuid) returns boolean
language sql security definer stable set search_path = public as $$
  select exists (select 1 from profiles where id = uid and (role = 'owner' or premium_until > now()))
$$;

-- Only this fixed Discord ID can ever be the owner.
create or replace function lock_owner() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if new.role = 'owner' and coalesce(new.discord_id, '') <> '1538531002148986992' then
    raise exception 'Only the fixed Discord ID can be the owner';
  end if;
  return new;
end $$;
drop trigger if exists lock_owner on profiles;
create trigger lock_owner before insert or update on profiles
  for each row execute function lock_owner();

-- A profile is created automatically when someone logs in with Discord for the first time.
create or replace function handle_new_user() returns trigger
language plpgsql security definer set search_path = public as $$
declare did text;
begin
  if new.raw_app_meta_data->>'provider' = 'discord' then
    did := coalesce(new.raw_user_meta_data->>'provider_id', new.raw_user_meta_data->>'sub');
  end if;
  insert into profiles (id, discord_name, avatar_url, discord_id, role)
  values (
    new.id,
    coalesce(new.raw_user_meta_data->>'full_name', new.raw_user_meta_data->>'name', 'user'),
    new.raw_user_meta_data->>'avatar_url',
    did,
    case when did = '1538531002148986992' then 'owner' else 'user' end
  )
  on conflict (id) do nothing;
  return new;
end $$;
drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created after insert on auth.users
  for each row execute function handle_new_user();

-- The app calls this when the signed-in user has no profile row yet (for example because the user
-- logged in before this script was run). It creates the row for the CURRENT user only.
create or replace function ensure_profile() returns void
language plpgsql security definer set search_path = public as $$
declare u record; did text;
begin
  if auth.uid() is null then return; end if;
  if exists (select 1 from profiles where id = auth.uid()) then return; end if;
  select * into u from auth.users where id = auth.uid();
  if not found then return; end if;
  select i.provider_id into did from auth.identities i
    where i.user_id = auth.uid() and i.provider = 'discord' limit 1;
  insert into profiles (id, discord_name, avatar_url, discord_id, role)
  values (
    auth.uid(),
    coalesce(u.raw_user_meta_data->>'full_name', u.raw_user_meta_data->>'name', 'user'),
    u.raw_user_meta_data->>'avatar_url',
    did,
    case when did = '1538531002148986992' then 'owner' else 'user' end
  )
  on conflict (id) do nothing;
end $$;
grant execute on function ensure_profile() to authenticated;

-- ---------- Playlist rules (enforced on the server, so a modified app can't bypass them) ----------
-- Free users: limited number of playlists (default 1), always private. Premium: public playlists allowed.
-- Blue tick is set by the server; the yellow "Official" tick can only be given by the owner.
create or replace function enforce_playlist_rules() returns trigger
language plpgsql security definer set search_path = public as $$
declare lim int; cnt int; is_banned boolean; owner_flag boolean;
begin
  select banned, (role = 'owner') into is_banned, owner_flag from profiles where id = new.owner_id;
  if is_banned then raise exception 'Account banned'; end if;
  new.owner_verified := coalesce(owner_flag, false);

  if tg_op = 'INSERT' then
    if new.official and not is_owner() then new.official := false; end if;
  elsif new.official is distinct from old.official and not is_owner() then
    raise exception 'Only the owner can give the Official tick';
  end if;

  if not is_premium(new.owner_id) then
    new.is_public := false;
    if tg_op = 'INSERT' then
      select free_playlist_limit into lim from app_config where id = 1;
      select count(*) into cnt from playlists where owner_id = new.owner_id;
      if cnt >= coalesce(lim, 1) then
        raise exception 'Free users can only create % playlist(s). Upgrade to Premium for more.', coalesce(lim, 1);
      end if;
    end if;
  end if;
  return new;
end $$;
drop trigger if exists playlist_rules on playlists;
create trigger playlist_rules before insert or update on playlists
  for each row execute function enforce_playlist_rules();

-- ---------- Row Level Security ----------
alter table profiles enable row level security;
alter table app_config enable row level security;
alter table playlists enable row level security;
alter table playlist_tracks enable row level security;

drop policy if exists "profile read" on profiles;
create policy "profile read" on profiles for select using (id = auth.uid() or is_owner());
drop policy if exists "owner edits profiles" on profiles;
create policy "owner edits profiles" on profiles for update using (is_owner()) with check (is_owner());

drop policy if exists "config read" on app_config;
create policy "config read" on app_config for select using (true);
drop policy if exists "owner edits config" on app_config;
create policy "owner edits config" on app_config for update using (is_owner()) with check (is_owner());

drop policy if exists "playlist read" on playlists;
create policy "playlist read" on playlists for select
  using (is_public or owner_id = auth.uid() or is_owner());
drop policy if exists "playlist insert" on playlists;
create policy "playlist insert" on playlists for insert with check (owner_id = auth.uid());
drop policy if exists "playlist update" on playlists;
create policy "playlist update" on playlists for update
  using (owner_id = auth.uid() or is_owner()) with check (owner_id = auth.uid() or is_owner());
drop policy if exists "playlist delete" on playlists;
create policy "playlist delete" on playlists for delete using (owner_id = auth.uid() or is_owner());

-- Songs of a playlist: readable if the playlist itself is readable (public, yours, or you are the owner)
drop policy if exists "pt read" on playlist_tracks;
create policy "pt read" on playlist_tracks for select
  using (exists (select 1 from playlists p where p.id = playlist_id));
drop policy if exists "pt insert" on playlist_tracks;
create policy "pt insert" on playlist_tracks for insert
  with check (exists (select 1 from playlists p where p.id = playlist_id and p.owner_id = auth.uid()));
drop policy if exists "pt delete" on playlist_tracks;
create policy "pt delete" on playlist_tracks for delete
  using (exists (select 1 from playlists p where p.id = playlist_id and p.owner_id = auth.uid()));

-- ---------- API permissions (GRANT) ----------
-- New Supabase projects do NOT give the API roles access to your tables automatically.
-- Without these lines the app shows "permission denied for table playlists" / "Couldn't load your profile".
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

alter default privileges in schema public grant select, insert, update, delete on tables to authenticated;
alter default privileges in schema public grant execute on functions to anon, authenticated;

-- ---------- Storage: playlist cover and background photos ----------
-- Public bucket "covers". Every user can upload only into a folder named after their own user id.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('covers', 'covers', true, 8388608, array['image/jpeg','image/png','image/webp','image/gif'])
on conflict (id) do update set public = true, file_size_limit = 8388608,
  allowed_mime_types = array['image/jpeg','image/png','image/webp','image/gif'];

drop policy if exists "covers read" on storage.objects;
create policy "covers read" on storage.objects for select using (bucket_id = 'covers');
drop policy if exists "covers upload" on storage.objects;
create policy "covers upload" on storage.objects for insert to authenticated
  with check (bucket_id = 'covers' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "covers delete" on storage.objects;
create policy "covers delete" on storage.objects for delete to authenticated
  using (bucket_id = 'covers' and (storage.foldername(name))[1] = auth.uid()::text);

-- ---------- Repair existing data ----------
-- 1) Create missing profiles for everyone who already logged in.
insert into profiles (id, discord_name, avatar_url, discord_id, role)
select
  u.id,
  coalesce(u.raw_user_meta_data->>'full_name', u.raw_user_meta_data->>'name', 'user'),
  u.raw_user_meta_data->>'avatar_url',
  (select i.provider_id from auth.identities i where i.user_id = u.id and i.provider = 'discord' limit 1),
  'user'
from auth.users u
where not exists (select 1 from profiles p where p.id = u.id);

-- 2) Fill in missing Discord IDs.
update profiles p set discord_id = i.provider_id
from auth.identities i
where i.user_id = p.id and i.provider = 'discord' and p.discord_id is null;

-- 3) Owner = the fixed Discord ID only.
update profiles set role = 'user'  where role = 'owner' and discord_id is distinct from '1538531002148986992';
update profiles set role = 'owner' where discord_id = '1538531002148986992';

-- 4) Blue tick for existing owner playlists.
update playlists set owner_verified = true
where owner_id in (select id from profiles where role = 'owner');

-- Check: you should see your row here (look at discord_id and role).
select id, discord_name, discord_id, role from profiles;
