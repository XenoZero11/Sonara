-- Sonara initial schema for a fresh Supabase project.
-- Tables, RLS policies, user-creation trigger and private Storage buckets.

-- profiles
create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  display_name text,
  avatar_url text,
  created_at timestamptz not null default now()
);

-- tracks
create table if not exists public.tracks (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  title text not null,
  artist text,
  album text,
  duration_ms int,
  audio_path text not null,
  cover_path text,
  created_at timestamptz not null default now()
);

-- playlists
create table if not exists public.playlists (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  name text not null,
  description text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

-- playlist_tracks
create table if not exists public.playlist_tracks (
  playlist_id uuid not null references public.playlists(id) on delete cascade,
  track_id uuid not null references public.tracks(id) on delete cascade,
  position int not null,
  added_at timestamptz not null default now(),
  primary key (playlist_id, track_id)
);

-- liked_songs
create table if not exists public.liked_songs (
  user_id uuid not null references auth.users(id) on delete cascade,
  track_id uuid not null references public.tracks(id) on delete cascade,
  liked_at timestamptz not null default now(),
  primary key (user_id, track_id)
);

-- play_history
create table if not exists public.play_history (
  id bigint generated always as identity primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  track_id uuid not null references public.tracks(id) on delete cascade,
  played_at timestamptz not null default now()
);

create index if not exists tracks_user_created_idx on public.tracks (user_id, created_at desc);
create index if not exists play_history_user_played_idx on public.play_history (user_id, played_at desc);

create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer set search_path = public
as $$
begin
  insert into public.profiles (id, display_name)
  values (new.id, new.raw_user_meta_data ->> 'display_name')
  on conflict (id) do nothing;
  return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

create or replace function public.touch_updated_at()
returns trigger language plpgsql as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

drop trigger if exists playlists_touch_updated_at on public.playlists;
create trigger playlists_touch_updated_at
  before update on public.playlists
  for each row execute function public.touch_updated_at();

alter table public.profiles enable row level security;
alter table public.tracks enable row level security;
alter table public.playlists enable row level security;
alter table public.playlist_tracks enable row level security;
alter table public.liked_songs enable row level security;
alter table public.play_history enable row level security;

create policy "profiles_select_own" on public.profiles for select using (id = auth.uid());
create policy "profiles_insert_own" on public.profiles for insert with check (id = auth.uid());
create policy "profiles_update_own" on public.profiles for update using (id = auth.uid()) with check (id = auth.uid());

create policy "tracks_select_own" on public.tracks for select using (user_id = auth.uid());
create policy "tracks_insert_own" on public.tracks for insert with check (user_id = auth.uid());
create policy "tracks_update_own" on public.tracks for update using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "tracks_delete_own" on public.tracks for delete using (user_id = auth.uid());

create policy "playlists_select_own" on public.playlists for select using (user_id = auth.uid());
create policy "playlists_insert_own" on public.playlists for insert with check (user_id = auth.uid());
create policy "playlists_update_own" on public.playlists for update using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "playlists_delete_own" on public.playlists for delete using (user_id = auth.uid());

create policy "playlist_tracks_all_own" on public.playlist_tracks
  for all
  using (
    exists (select 1 from public.playlists p where p.id = playlist_id and p.user_id = auth.uid())
    and exists (select 1 from public.tracks t where t.id = track_id and t.user_id = auth.uid())
  )
  with check (
    exists (select 1 from public.playlists p where p.id = playlist_id and p.user_id = auth.uid())
    and exists (select 1 from public.tracks t where t.id = track_id and t.user_id = auth.uid())
  );

create policy "liked_songs_all_own" on public.liked_songs
  for all
  using (
    user_id = auth.uid()
    and exists (select 1 from public.tracks t where t.id = track_id and t.user_id = auth.uid())
  )
  with check (
    user_id = auth.uid()
    and exists (select 1 from public.tracks t where t.id = track_id and t.user_id = auth.uid())
  );

create policy "play_history_select_own" on public.play_history
  for select using (user_id = auth.uid());
create policy "play_history_insert_own" on public.play_history
  for insert with check (
    user_id = auth.uid()
    and exists (select 1 from public.tracks t where t.id = track_id and t.user_id = auth.uid())
  );

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values
  ('audio', 'audio', false, 52428800, array['audio/mpeg', 'audio/mp3']),
  ('covers', 'covers', false, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do update set
  public = excluded.public,
  file_size_limit = excluded.file_size_limit,
  allowed_mime_types = excluded.allowed_mime_types;

create policy "storage_audio_covers_select_own" on storage.objects
  for select using (
    bucket_id in ('audio', 'covers')
    and (storage.foldername(name))[1] = auth.uid()::text
  );
create policy "storage_audio_covers_insert_own" on storage.objects
  for insert with check (
    bucket_id in ('audio', 'covers')
    and (storage.foldername(name))[1] = auth.uid()::text
  );
create policy "storage_audio_covers_update_own" on storage.objects
  for update using (
    bucket_id in ('audio', 'covers')
    and (storage.foldername(name))[1] = auth.uid()::text
  ) with check (
    bucket_id in ('audio', 'covers')
    and (storage.foldername(name))[1] = auth.uid()::text
  );
create policy "storage_audio_covers_delete_own" on storage.objects
  for delete using (
    bucket_id in ('audio', 'covers')
    and (storage.foldername(name))[1] = auth.uid()::text
  );
