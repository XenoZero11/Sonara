import 'package:flutter/foundation.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/errors/friendly_error.dart';
import '../domain/playlist.dart';
import '../domain/playlist_repository.dart';
import '../domain/track.dart';
import '../domain/track_repository.dart';

/// State for one playlist detail screen: metadata, ordered tracks, and
/// optimistic reorder/remove/add operations against [PlaylistRepository].
class PlaylistDetailController extends ChangeNotifier {
  PlaylistDetailController({
    required this.playlistRepository,
    required this.trackRepository,
    required this.playlistId,
  });

  final PlaylistRepository playlistRepository;
  final TrackRepository trackRepository;
  final String playlistId;

  Playlist? _playlist;
  List<Track> _tracks = [];
  bool _isLoading = false;
  String? _error;
  bool _loaded = false;
  bool _disposed = false;

  Playlist? get playlist => _playlist;
  List<Track> get tracks => List<Track>.unmodifiable(_tracks);
  bool get isLoading => _isLoading;
  String? get error => _error;

  /// Whether [load] has been attempted at least once.
  bool get hasLoaded => _loaded;

  void _notify() {
    if (!_disposed) notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }

  Future<void> load() async {
    _isLoading = true;
    _error = null;
    _notify();
    try {
      final playlists = await playlistRepository.getPlaylists();
      Playlist? matched;
      for (final playlist in playlists) {
        if (playlist.playlistId == playlistId) {
          matched = playlist;
          break;
        }
      }
      _playlist = matched;
      _tracks = await playlistRepository.getPlaylistTracks(playlistId);
    } catch (e) {
      _error = 'Could not load this playlist.';
    } finally {
      _isLoading = false;
      _loaded = true;
      _notify();
    }
  }

  Future<void> deletePlaylist() async {
    try {
      await playlistRepository.deletePlaylist(playlistId);
    } catch (e) {
      throw AppException(
        friendlyErrorMessage(e, fallback: 'Could not delete this playlist.'),
      );
    }
  }

  Future<void> updatePlaylist(String title, String? description) async {
    final current = _playlist;
    if (current == null) {
      throw const AppException('Could not update this playlist.');
    }
    final trimmedTitle = title.trim();
    final trimmedDescription = description?.trim();
    final normalizedDescription =
        (trimmedDescription == null || trimmedDescription.isEmpty)
        ? null
        : trimmedDescription;
    try {
      await playlistRepository.updatePlaylist(
        playlistId,
        trimmedTitle,
        normalizedDescription,
      );
    } catch (e) {
      throw AppException(
        friendlyErrorMessage(e, fallback: 'Could not update this playlist.'),
      );
    }
    _playlist = Playlist(
      playlistId: current.playlistId,
      title: trimmedTitle,
      description: normalizedDescription,
      thumbnailUrl: current.thumbnailUrl,
      trackCount: current.trackCount,
      isOwner: current.isOwner,
    );
    _notify();
  }

  Future<void> removeTrack(Track track) async {
    try {
      await playlistRepository.removeTrack(playlistId, track.videoId);
    } catch (e) {
      throw AppException(
        friendlyErrorMessage(
          e,
          fallback: 'Could not remove the track from this playlist.',
        ),
      );
    }
    _tracks = _tracks.where((t) => t.videoId != track.videoId).toList();
    _notify();
  }

  Future<void> reorder(int oldIndex, int newIndex) async {
    final previous = List<Track>.from(_tracks);
    if (oldIndex < 0 ||
        oldIndex >= _tracks.length ||
        newIndex < 0 ||
        newIndex >= _tracks.length ||
        oldIndex == newIndex) {
      return;
    }
    final moved = _tracks.removeAt(oldIndex);
    _tracks.insert(newIndex, moved);
    _notify();
    try {
      await playlistRepository.reorderTracks(
        playlistId,
        _tracks.map((t) => t.videoId).toList(),
      );
    } catch (e) {
      _tracks = previous;
      _notify();
      throw AppException(
        friendlyErrorMessage(e, fallback: 'Could not reorder this playlist.'),
      );
    }
  }

  Future<List<Track>> availableForAdd() async {
    try {
      final tracks = await trackRepository.getTracks();
      final ids = _tracks.map((t) => t.videoId).toSet();
      return tracks.where((t) => !ids.contains(t.videoId)).toList();
    } catch (e) {
      throw AppException(
        friendlyErrorMessage(e, fallback: 'Could not load your library.'),
      );
    }
  }

  Future<void> addTrack(Track track) async {
    try {
      await playlistRepository.addTrack(playlistId, track.videoId);
    } catch (e) {
      throw AppException(
        friendlyErrorMessage(
          e,
          fallback: 'Could not add the track to this playlist.',
        ),
      );
    }
    if (!_tracks.any((t) => t.videoId == track.videoId)) {
      _tracks = [..._tracks, track];
      _notify();
    }
    try {
      final fresh = await playlistRepository.getPlaylistTracks(playlistId);
      _tracks = fresh;
      _notify();
    } catch (_) {
      // Best-effort refresh; the added track is already in the local list.
    }
  }
}
