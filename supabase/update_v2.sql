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
