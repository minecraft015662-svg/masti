-- Profile fix: jin users ne SQL chalane se PEHLE login kiya tha, unki profile ban hi nahi thi.
-- Supabase > SQL Editor me poora paste karke Run karo, phir app me Refresh dabao.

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

-- Check: ye query me aapki row dikhni chahiye (discord_id aur role dekho)
select id, discord_name, discord_id, role from profiles;
