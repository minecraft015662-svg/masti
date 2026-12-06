-- Run this once if you only need the photo upload bucket (full_setup.sql already contains it).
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

