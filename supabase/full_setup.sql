-- NOVA MUSIC FULL SETUP: Supabase > SQL Editor me poora paste karke EK BAAR Run karo (naye project pe).

create table profiles (
  id uuid primary key references auth.users on delete cascade,
  discord_name text,
  avatar_url text,
  role text not null default 'user' check (role in ('user','owner')),
  premium_until timestamptz,
  banned boolean not null default false,
  created_at timestamptz not null default now()
);

create table app_config (
  id int primary key default 1 check (id = 1),
  maintenance boolean not null default false,
  announcement text not null default '',
  downloads_enabled boolean not null default true,
  free_playlist_limit int not null default 1
);
insert into app_config (id) values (1);

create table playlists (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references profiles(id) on delete cascade,
  owner_name text not null default '',
  name text not null,
  is_public boolean not null default false,
  created_at timestamptz not null default now()
);

create table playlist_tracks (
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

-- Helpers
create or replace function is_owner() returns boolean
language sql security definer stable set search_path = public as $$
  select exists (select 1 from profiles where id = auth.uid() and role = 'owner')
$$;

create or replace function is_premium(uid uuid) returns boolean
language sql security definer stable set search_path = public as $$
  select exists (select 1 from profiles where id = uid and (role = 'owner' or premium_until > now()))
$$;

-- Naya user (Discord login) aate hi profile ban jaye
create or replace function handle_new_user() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  insert into profiles (id, discord_name, avatar_url)
  values (
    new.id,
    coalesce(new.raw_user_meta_data->>'full_name', new.raw_user_meta_data->>'name', 'user'),
    new.raw_user_meta_data->>'avatar_url'
  );
  return new;
end $$;
create trigger on_auth_user_created after insert on auth.users
  for each row execute function handle_new_user();

-- Playlist rules (server pe enforce hote hain, app hack karke bypass nahi hote):
-- free user: sirf N playlists (default 1) aur hamesha private. Premium: public bhi.
create or replace function enforce_playlist_rules() returns trigger
language plpgsql security definer set search_path = public as $$
declare lim int; cnt int; is_banned boolean;
begin
  select banned into is_banned from profiles where id = new.owner_id;
  if is_banned then raise exception 'Account banned'; end if;
  if not is_premium(new.owner_id) then
    new.is_public := false;
    if tg_op = 'INSERT' then
      select free_playlist_limit into lim from app_config where id = 1;
      select count(*) into cnt from playlists where owner_id = new.owner_id;
      if cnt >= coalesce(lim, 1) then
        raise exception 'Free users ke liye sirf % playlist allowed hai', coalesce(lim, 1);
      end if;
    end if;
  end if;
  return new;
end $$;
create trigger playlist_rules before insert or update on playlists
  for each row execute function enforce_playlist_rules();

-- Row Level Security
alter table profiles enable row level security;
alter table app_config enable row level security;
alter table playlists enable row level security;
alter table playlist_tracks enable row level security;

create policy "profile read" on profiles for select using (id = auth.uid() or is_owner());
create policy "owner edits profiles" on profiles for update using (is_owner()) with check (is_owner());

create policy "config read" on app_config for select using (true);
create policy "owner edits config" on app_config for update using (is_owner()) with check (is_owner());

create policy "playlist read" on playlists for select
  using (is_public or owner_id = auth.uid() or is_owner());
create policy "playlist insert" on playlists for insert with check (owner_id = auth.uid());
create policy "playlist update" on playlists for update
  using (owner_id = auth.uid() or is_owner()) with check (owner_id = auth.uid() or is_owner());
create policy "playlist delete" on playlists for delete using (owner_id = auth.uid() or is_owner());

create policy "pt read" on playlist_tracks for select
  using (exists (select 1 from playlists p where p.id = playlist_id));
create policy "pt insert" on playlist_tracks for insert
  with check (exists (select 1 from playlists p where p.id = playlist_id and p.owner_id = auth.uid()));
create policy "pt delete" on playlist_tracks for delete
  using (exists (select 1 from playlists p where p.id = playlist_id and p.owner_id = auth.uid()));

-- Pehle login ke baad apne aap ko OWNER banane ke liye (apna discord name daalo):
-- update profiles set role = 'owner' where discord_name = 'YOUR_DISCORD_NAME';


-- ===== v2 update (ticks, GIF, owner ID lock) =====
-- NOVA MUSIC v2 update: Supabase > SQL Editor me poora paste karke ek baar Run karo.
-- (schema.sql pehle chala chuke ho to bas yahi chalao.)

-- 1) Naye columns
alter table profiles  add column if not exists discord_id text;
alter table playlists add column if not exists cover_url text not null default '';
alter table playlists add column if not exists bg_url text not null default '';
alter table playlists add column if not exists official boolean not null default false;
alter table playlists add column if not exists owner_verified boolean not null default false;

-- 2) Purane users ka Discord ID bharo (auth.identities user ke control me nahi hoti, isliye safe hai)
update profiles p set discord_id = i.provider_id
from auth.identities i
where i.user_id = p.id and i.provider = 'discord' and p.discord_id is null;

-- 3) Owner sirf ek fixed Discord ID
update profiles set role = 'user'  where role = 'owner' and discord_id is distinct from '1538531002148986992';
update profiles set role = 'owner' where discord_id = '1538531002148986992';

create or replace function lock_owner() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if new.role = 'owner' and coalesce(new.discord_id, '') <> '1538531002148986992' then
    raise exception 'Sirf fixed Discord ID owner ban sakti hai';
  end if;
  return new;
end $$;
drop trigger if exists lock_owner on profiles;
create trigger lock_owner before insert or update on profiles
  for each row execute function lock_owner();

-- 4) Naya user aate hi: Discord ID save, aur owner ID ho to owner role
--    (raw_app_meta_data user edit nahi kar sakta, isliye email signup se fake nahi hoga)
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
  );
  return new;
end $$;

-- 5) Playlist rules: blue tick (owner ki playlist) server set karta hai,
--    yellow "Official" tick sirf owner de sakta hai.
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
    raise exception 'Official tick sirf owner de sakta hai';
  end if;

  if not is_premium(new.owner_id) then
    new.is_public := false;
    if tg_op = 'INSERT' then
      select free_playlist_limit into lim from app_config where id = 1;
      select count(*) into cnt from playlists where owner_id = new.owner_id;
      if cnt >= coalesce(lim, 1) then
        raise exception 'Free users ke liye sirf % playlist allowed hai', coalesce(lim, 1);
      end if;
    end if;
  end if;
  return new;
end $$;

-- 6) Purani owner playlists ko blue tick
update playlists set owner_verified = true
where owner_id in (select id from profiles where role = 'owner');


-- ===== Purane logins ke liye missing profiles =====
insert into profiles (id, discord_name, avatar_url, discord_id, role)
select
  u.id,
  coalesce(u.raw_user_meta_data->>'full_name', u.raw_user_meta_data->>'name', 'user'),
  u.raw_user_meta_data->>'avatar_url',
  (select i.provider_id from auth.identities i where i.user_id = u.id and i.provider = 'discord' limit 1),
  'user'
from auth.users u
where not exists (select 1 from profiles p where p.id = u.id);

-- Fixed owner Discord ID ko owner banao
update profiles set role = 'owner' where discord_id = '1538531002148986992';
