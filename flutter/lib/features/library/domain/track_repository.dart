import '../../upload/domain/upload_track_input.dart';
import 'track.dart';

abstract class TrackRepository {
  Future<List<Track>> getTracks();
  Future<List<Track>> searchTracks(String query);
  Future<Track> uploadTrack(UploadTrackInput input);
  Future<void> deleteTrack(Track track);
  Future<String> getSignedAudioUrl(Track track);
  Future<Map<String, String>> getSignedAudioUrls(List<Track> tracks);
  Future<List<Track>> getLikedTracks();
  Future<void> setLiked(String trackId, bool liked);
}
