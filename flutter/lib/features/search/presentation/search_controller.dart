import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/errors/friendly_error.dart';
import '../../../core/providers.dart';
import '../../library/domain/playlist.dart';
import '../../library/domain/playlist_repository.dart';
import '../../library/domain/track.dart';
import '../../library/domain/track_repository.dart';
import '../../library/presentation/library_providers.dart';

class SearchState {
  const SearchState({
    this.query = '',
    this.isSearching = false,
    this.hasSearched = false,
    this.results = const [],
    this.error,
    this.message,
  });

  final String query;
  final bool isSearching;
  final bool hasSearched;
  final List<Track> results;
  final String? error;
  final String? message;

  SearchState copyWith({
    String? query,
    bool? isSearching,
    bool? hasSearched,
    List<Track>? results,
    String? error,
    String? message,
    bool clearError = false,
    bool clearMessage = false,
  }) {
    return SearchState(
      query: query ?? this.query,
      isSearching: isSearching ?? this.isSearching,
      hasSearched: hasSearched ?? this.hasSearched,
      results: results ?? this.results,
      error: clearError ? null : error ?? this.error,
      message: clearMessage ? null : message ?? this.message,
    );
  }
}

class SongSearchController extends Notifier<SearchState> {
  Timer? _debounce;
  int _token = 0;

  TrackRepository get _trackRepository => ref.read(trackRepositoryProvider);
  PlaylistRepository get _playlistRepository =>
      ref.read(playlistRepositoryProvider);

  @override
  SearchState build() {
    ref.onDispose(() => _debounce?.cancel());
    return const SearchState();
  }

  void onQueryChanged(String query) {
    _debounce?.cancel();
    _debounce = null;
    state = state.copyWith(
      query: query,
      clearError: true,
      clearMessage: true,
    );
    if (query.trim().isEmpty) {
      _token++;
      state = const SearchState();
      return;
    }
    _debounce = Timer(const Duration(milliseconds: 300), () {
      unawaited(_run(query));
    });
  }

  Future<void> submit() async {
    _debounce?.cancel();
    _debounce = null;
    final query = state.query;
    if (query.trim().isEmpty) return;
    await _run(query);
  }

  Future<void> _run(String query) async {
    final token = ++_token;
    final trimmed = query.trim();
    state = state.copyWith(
      isSearching: true,
      clearError: true,
      hasSearched: true,
    );
    try {
      final results = await _trackRepository.searchTracks(trimmed);
      if (!ref.mounted || token != _token || state.query != query) return;
      state = state.copyWith(
        isSearching: false,
        results: results,
        hasSearched: true,
      );
    } catch (_) {
      if (!ref.mounted || token != _token || state.query != query) return;
      state = state.copyWith(
        isSearching: false,
        results: const [],
        error: 'Could not search your library.',
        hasSearched: true,
      );
    }
  }

  void clear() {
    _debounce?.cancel();
    _debounce = null;
    _token++;
    state = const SearchState();
  }

  Future<List<Playlist>> loadPlaylists() async {
    try {
      return await _playlistRepository.getPlaylists();
    } catch (e) {
      throw AppException(
        friendlyErrorMessage(e, fallback: 'Could not load your playlists.'),
      );
    }
  }

  Future<void> addTrackToPlaylist(Track track, Playlist playlist) async {
    try {
      await _playlistRepository.addTrack(playlist.playlistId, track.videoId);
      if (!ref.mounted) return;
      if (isProviderActive(ref, libraryControllerProvider)) {
        unawaited(
          ref.read(libraryControllerProvider.notifier).refresh(silent: true),
        );
      }
      state = state.copyWith(message: 'Added to ${playlist.title}');
    } catch (e) {
      if (!ref.mounted) return;
      state = state.copyWith(
        message: e is AppException
            ? e.message
            : friendlyErrorMessage(
                e,
                fallback: 'Could not add the track to that playlist.',
              ),
      );
    }
  }

  void dismissMessage() {
    state = state.copyWith(clearMessage: true);
  }
}
