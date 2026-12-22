import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/errors/friendly_error.dart';
import '../../../core/providers.dart';
import '../../../core/supabase/supabase_gateways.dart';
import '../../auth/presentation/auth_providers.dart';
import '../data/supabase_playlist_repository.dart';
import '../data/supabase_track_repository.dart';
import '../domain/playlist.dart';
import '../domain/playlist_repository.dart';
import '../domain/track.dart';
import '../domain/track_repository.dart';
import 'playlist_detail_controller.dart';

final trackRepositoryProvider = Provider<TrackRepository>((ref) {
  final client = ref.watch(supabaseClientProvider);
  return SupabaseTrackRepository(
    remote: SupabaseTrackRemoteDataSource(client),
    storage: SupabaseStorageGateway(client),
    currentUserId: () =>
        ref.read(sessionControllerProvider.notifier).currentUserId,
  );
});

final playlistRepositoryProvider = Provider<PlaylistRepository>((ref) {
  final client = ref.watch(supabaseClientProvider);
  return SupabasePlaylistRepository(
    remote: SupabasePlaylistRemoteDataSource(client),
    storage: SupabaseStorageGateway(client),
    currentUserId: () =>
        ref.read(sessionControllerProvider.notifier).currentUserId,
  );
});

class LibrarySnapshot {
  const LibrarySnapshot({
    this.tracks = const [],
    this.liked = const [],
    this.playlists = const [],
  });

  final List<Track> tracks;
  final List<Track> liked;
  final List<Playlist> playlists;

  LibrarySnapshot copyWith({
    List<Track>? tracks,
    List<Track>? liked,
    List<Playlist>? playlists,
  }) {
    return LibrarySnapshot(
      tracks: tracks ?? this.tracks,
      liked: liked ?? this.liked,
      playlists: playlists ?? this.playlists,
    );
  }
}

class LibraryController extends AsyncNotifier<LibrarySnapshot> {
  TrackRepository get _trackRepository => ref.read(trackRepositoryProvider);
  PlaylistRepository get _playlistRepository =>
      ref.read(playlistRepositoryProvider);

  @override
  Future<LibrarySnapshot> build() async {
    try {
      final results = await Future.wait<Object>([
        _trackRepository.getTracks(),
        _playlistRepository.getPlaylists(),
      ]);
      final tracks = results[0] as List<Track>;
      return LibrarySnapshot(
        tracks: tracks,
        liked: [for (final t in tracks) if (t.isLiked) t],
        playlists: results[1] as List<Playlist>,
      );
    } catch (error) {
      throw AppException(
        friendlyErrorMessage(error, fallback: 'Could not load your library.'),
      );
    }
  }

  Future<void> refresh({bool silent = false}) async {
    if (!silent) {
      // ignore: invalid_use_of_internal_member
      state = const AsyncLoading<LibrarySnapshot>().copyWithPrevious(state);
    }
    final next = await AsyncValue.guard<LibrarySnapshot>(build);
    if (!ref.mounted) return;
    state = next;
  }

  Future<void> deleteTrack(Track track) async {
    try {
      await _trackRepository.deleteTrack(track);
    } catch (error) {
      throw AppException(
        friendlyErrorMessage(error, fallback: 'Could not delete this song.'),
      );
    }
    if (!ref.mounted) return;
    final current = state.value;
    if (current == null) return;
    state = AsyncData(
      current.copyWith(
        tracks: [
          for (final entry in current.tracks)
            if (entry.videoId != track.videoId) entry,
        ],
        liked: [
          for (final entry in current.liked)
            if (entry.videoId != track.videoId) entry,
        ],
      ),
    );
  }

  Future<void> unlike(Track track) async {
    final previous = state.value;
    if (previous != null) {
      state = AsyncData(
        previous.copyWith(
          liked: [
            for (final entry in previous.liked)
              if (entry.videoId != track.videoId) entry,
          ],
        ),
      );
    }
    try {
      await _trackRepository.setLiked(track.videoId, false);
    } catch (error) {
      if (previous != null && ref.mounted) {
        state = AsyncData(previous);
      }
      throw AppException(
        friendlyErrorMessage(error, fallback: 'Could not update like.'),
      );
    }
  }

  Future<Playlist> createPlaylist(String title, String? description) async {
    final Playlist playlist;
    try {
      playlist = await _playlistRepository.createPlaylist(title, description);
    } catch (error) {
      throw AppException(
        friendlyErrorMessage(error, fallback: 'Could not create playlist.'),
      );
    }
    if (ref.mounted) {
      final current = state.value ?? const LibrarySnapshot();
      state = AsyncData(
        current.copyWith(playlists: [playlist, ...current.playlists]),
      );
    }
    return playlist;
  }

  Future<void> deletePlaylist(Playlist playlist) async {
    try {
      await _playlistRepository.deletePlaylist(playlist.playlistId);
    } catch (error) {
      throw AppException(
        friendlyErrorMessage(
          error,
          fallback: 'Could not delete this playlist.',
        ),
      );
    }
    if (!ref.mounted) return;
    final current = state.value;
    if (current == null) return;
    state = AsyncData(
      current.copyWith(
        playlists: [
          for (final entry in current.playlists)
            if (entry.playlistId != playlist.playlistId) entry,
        ],
      ),
    );
  }
}

final libraryControllerProvider =
    AsyncNotifierProvider<LibraryController, LibrarySnapshot>(
      LibraryController.new,
      retry: (_, _) => null,
    );

final playlistDetailControllerProvider =
    Provider.autoDispose.family<PlaylistDetailController, String>((
      ref,
      playlistId,
    ) {
      final controller = PlaylistDetailController(
        playlistRepository: ref.watch(playlistRepositoryProvider),
        trackRepository: ref.watch(trackRepositoryProvider),
        playlistId: playlistId,
      );
      ref.onDispose(controller.dispose);
      return controller;
    });
