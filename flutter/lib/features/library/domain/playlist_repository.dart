import 'playlist.dart';
import 'track.dart';

abstract class PlaylistRepository {
  Future<List<Playlist>> getPlaylists();
  Future<List<Track>> getPlaylistTracks(String playlistId);
  Future<Playlist> createPlaylist(String name, String? description);
  Future<void> updatePlaylist(
    String playlistId,
    String name,
    String? description,
  );
  Future<void> deletePlaylist(String playlistId);
  Future<void> addTrack(String playlistId, String trackId);
  Future<void> removeTrack(String playlistId, String trackId);
  Future<void> reorderTracks(String playlistId, List<String> orderedTrackIds);
}
