-- Supabase > SQL Editor me poora paste karke Run karo.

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
