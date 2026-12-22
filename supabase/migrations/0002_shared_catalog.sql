-- 0002_shared_catalog.sql
-- Katalog bersama: semua user yang login bisa melihat & memutar lagu semua akun.
-- Jalankan manual di Supabase Dashboard -> SQL Editor (butuh akses admin project).
-- Upload/update/delete track dan file storage tetap hanya untuk pemiliknya.

begin;

drop policy if exists "tracks_select_own" on public.tracks;
drop policy if exists "tracks_select_authenticated" on public.tracks;
create policy "tracks_select_authenticated" on public.tracks
  for select using (auth.role() = 'authenticated');

drop policy if exists "liked_songs_all_own" on public.liked_songs;
drop policy if exists "liked_songs_all_authenticated" on public.liked_songs;
create policy "liked_songs_all_authenticated" on public.liked_songs
  for all
  using (user_id = auth.uid())
  with check (user_id = auth.uid());

drop policy if exists "play_history_insert_own" on public.play_history;
drop policy if exists "play_history_insert_authenticated" on public.play_history;
create policy "play_history_insert_authenticated" on public.play_history
  for insert with check (user_id = auth.uid());

drop policy if exists "playlist_tracks_all_own" on public.playlist_tracks;
drop policy if exists "playlist_tracks_all_playlist_owner" on public.playlist_tracks;
create policy "playlist_tracks_all_playlist_owner" on public.playlist_tracks
  for all
  using (
    exists (select 1 from public.playlists p
            where p.id = playlist_id and p.user_id = auth.uid())
  )
  with check (
    exists (select 1 from public.playlists p
            where p.id = playlist_id and p.user_id = auth.uid())
  );

drop policy if exists "storage_audio_covers_select_own" on storage.objects;
drop policy if exists "storage_audio_covers_select_authenticated" on storage.objects;
create policy "storage_audio_covers_select_authenticated" on storage.objects
  for select using (
    bucket_id in ('audio', 'covers')
    and auth.role() = 'authenticated'
  );

commit;
