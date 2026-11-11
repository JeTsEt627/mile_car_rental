create table if not exists public.profiles (
 id uuid primary key references auth.users(id) on delete cascade,
 surname text not null check (length(trim(surname)) > 0),
 first_name text not null check (length(trim(first_name)) > 0),
 patronymic text not null default '',
 birth_date date not null check (birth_date <= current_date),
 gender text not null check (gender in ('male','female')),
 license_number text not null check (char_length(license_number) = 10),
 license_issued date not null check (license_issued <= current_date),
 avatar_path text,
 license_path text not null,
 passport_path text not null,
 constraint own_documents check (
  license_path = id::text || '/license' and passport_path = id::text || '/passport'
  and (avatar_path is null or avatar_path = id::text || '/avatar'))
);
alter table public.profiles enable row level security;
revoke all on public.profiles from anon;
grant select, insert, update, delete on public.profiles to authenticated;
create policy profiles_owner on public.profiles for all to authenticated
 using ((select auth.uid()) = id) with check ((select auth.uid()) = id);
insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values ('mile-documents','mile-documents',false,10485760,array['image/jpeg','image/png','image/webp'])
on conflict(id) do update set public=false,file_size_limit=excluded.file_size_limit,allowed_mime_types=excluded.allowed_mime_types;
create policy documents_owner on storage.objects for all to authenticated
 using (bucket_id='mile-documents' and (storage.foldername(name))[1]=(select auth.uid())::text)
 with check (bucket_id='mile-documents' and (storage.foldername(name))[1]=(select auth.uid())::text);
