import 'dart:async';

import 'package:sonara/features/history/domain/history_entry.dart';
import 'package:sonara/features/history/domain/history_repository.dart';
import 'package:sonara/features/library/domain/playlist.dart';
import 'package:sonara/features/library/domain/playlist_repository.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/domain/track_repository.dart';
import 'package:sonara/features/player/domain/playback_engine.dart';
import 'package:sonara/features/player/domain/playback_models.dart';
import 'package:sonara/features/upload/domain/upload_track_input.dart';

class SetQueueCall {
  const SetQueueCall({required this.items, required this.initialIndex});

  final List<EngineQueueItem> items;
  final int initialIndex;
}

class FakePlaybackEngine implements PlaybackEngine {
  final _currentIndex = StreamController<int?>.broadcast(sync: true);
  final _playing = StreamController<bool>.broadcast(sync: true);
  final _position = StreamController<Duration>.broadcast(sync: true);
  final _duration = StreamController<Duration>.broadcast(sync: true);
  final _completed = StreamController<bool>.broadcast(sync: true);

  final List<SetQueueCall> setQueueCalls = [];
  final List<int> playIndexCalls = [];
  final List<Duration> seekCalls = [];
  final List<double> volumeCalls = [];
  final List<RepeatMode> loopModeCalls = [];
  final List<String> eventLog = [];
  int playCalls = 0;
  int pauseCalls = 0;
  int stopCalls = 0;
  int disposeCalls = 0;
  Object? setQueueError;
  Object? playIndexError;

  @override
  Stream<int?> get currentIndexStream => _currentIndex.stream;

  @override
  Stream<bool> get playingStream => _playing.stream;

  @override
  Stream<Duration> get positionStream => _position.stream;

  @override
  Stream<Duration> get durationStream => _duration.stream;

  @override
  Stream<bool> get completedStream => _completed.stream;

  void emitIndex(int? index) => _currentIndex.add(index);
  void emitPlaying(bool playing) => _playing.add(playing);
  void emitPosition(Duration position) => _position.add(position);
  void emitDuration(Duration duration) => _duration.add(duration);
  void emitCompleted(bool completed) => _completed.add(completed);

  @override
  Future<void> setQueue(
    List<EngineQueueItem> items, {
    required int initialIndex,
  }) async {
    setQueueCalls.add(
      SetQueueCall(
        items: List<EngineQueueItem>.unmodifiable(items),
        initialIndex: initialIndex,
      ),
    );
    eventLog.add('setQueue');
    final error = setQueueError;
    if (error != null) throw error;
  }

  @override
  Future<void> playIndex(int index) async {
    playIndexCalls.add(index);
    eventLog.add('playIndex:$index');
    final error = playIndexError;
    if (error != null) throw error;
  }

  @override
  Future<void> play() async {
    playCalls++;
    eventLog.add('play');
  }

  @override
  Future<void> pause() async {
    pauseCalls++;
    eventLog.add('pause');
  }

  @override
  Future<void> seek(Duration position) async {
    seekCalls.add(position);
    eventLog.add('seek:${position.inMilliseconds}');
  }

  @override
  Future<void> setVolume(double volume) async {
    volumeCalls.add(volume);
  }

  @override
  Future<void> setLoopMode(RepeatMode mode) async {
    loopModeCalls.add(mode);
  }

  @override
  Future<void> stop() async {
    stopCalls++;
    eventLog.add('stop');
  }

  @override
  Future<void> dispose() async {
    disposeCalls++;
    await _currentIndex.close();
    await _playing.close();
    await _position.close();
    await _duration.close();
    await _completed.close();
  }
}

class FakeTrackRepository implements TrackRepository {
  final Map<String, String> urls = {
    'a': 'https://a',
    'b': 'https://b',
    'c': 'https://c',
  };
  final List<List<Track>> signedAudioUrlsCalls = [];
  final List<Track> signedAudioUrlCalls = [];
  final List<(String, bool)> setLikedCalls = [];
  final List<Track> deletedTracks = [];
  List<Track> tracks = [];
  List<Track> liked = [];
  Completer<void>? blockNextUrls;
  Completer<void>? blockNextGetTracks;
  Object? urlsError;
  bool failLike = false;
  bool failSetLiked = false;
  bool failGetTracks = false;
  bool failGetLikedTracks = false;
  bool failDeleteTrack = false;
  final List<UploadTrackInput> uploadCalls = [];
  Completer<void>? uploadCompleter;
  Object? uploadError;
  bool failUpload = false;
  Track? uploadResult;
  int getTracksCalls = 0;
  int getLikedTracksCalls = 0;
  final List<String> searchCalls = [];
  final Map<String, Completer<List<Track>>> searchCompleters = {};
  List<Track> searchResults = [];
  Object? searchError;
  bool failSearch = false;

  @override
  Future<Map<String, String>> getSignedAudioUrls(List<Track> tracks) async {
    signedAudioUrlsCalls.add(List<Track>.unmodifiable(tracks));
    final gate = blockNextUrls;
    if (gate != null) {
      blockNextUrls = null;
      await gate.future;
    }
    final error = urlsError;
    if (error != null) throw error;
    return {
      for (final track in tracks)
        if (urls.containsKey(track.videoId))
          track.videoId: urls[track.videoId]!,
    };
  }

  @override
  Future<String> getSignedAudioUrl(Track track) async {
    signedAudioUrlCalls.add(track);
    final url = urls[track.videoId];
    if (url == null) throw Exception('No signed URL for ${track.videoId}');
    return url;
  }

  @override
  Future<void> setLiked(String trackId, bool liked) async {
    setLikedCalls.add((trackId, liked));
    if (failLike || failSetLiked) throw Exception('like failed');
  }

  @override
  Future<List<Track>> getTracks() async {
    getTracksCalls++;
    final gate = blockNextGetTracks;
    if (gate != null) {
      blockNextGetTracks = null;
      await gate.future;
    }
    if (failGetTracks) throw Exception('getTracks failed');
    return List<Track>.of(tracks);
  }

  @override
  Future<List<Track>> searchTracks(String query) async {
    searchCalls.add(query);
    final pending = searchCompleters.remove(query);
    if (pending != null) return pending.future;
    if (failSearch) throw searchError ?? Exception('searchTracks failed');
    return List<Track>.of(searchResults);
  }

  @override
  Future<Track> uploadTrack(UploadTrackInput input) async {
    uploadCalls.add(input);
    final gate = uploadCompleter;
    if (gate != null) await gate.future;
    if (failUpload) throw uploadError ?? Exception('upload failed');
    return uploadResult ??
        Track(
          videoId: 'uploaded-${uploadCalls.length}',
          title: input.title,
          artist: input.artist ?? '',
          album: input.album,
          durationMs: input.durationMs,
          audioPath: 'user-1/uploaded-${uploadCalls.length}.mp3',
        );
  }

  @override
  Future<void> deleteTrack(Track track) async {
    if (failDeleteTrack) throw Exception('deleteTrack failed');
    deletedTracks.add(track);
  }

  @override
  Future<List<Track>> getLikedTracks() async {
    getLikedTracksCalls++;
    if (failGetLikedTracks) throw Exception('getLikedTracks failed');
    return List<Track>.of(liked);
  }
}

class FakePlaylistRepository implements PlaylistRepository {
  List<Playlist> playlists = [];
  List<Track> playlistTracks = [];
  Map<String, Track> catalog = {};
  final List<(String, String?)> createCalls = [];
  final List<String> deleteCalls = [];
  final List<(String, String)> addTrackCalls = [];
  final List<(String, String)> removeTrackCalls = [];
  final List<(String, List<String>)> reorderCalls = [];
  Completer<void>? reorderCompleter;
  int getPlaylistsCalls = 0;
  int getPlaylistTracksCalls = 0;
  bool failGetPlaylists = false;
  bool failGetPlaylistTracks = false;
  bool failCreate = false;
  bool failDelete = false;
  bool failAddTrack = false;
  bool failRemoveTrack = false;
  bool failReorder = false;
  Object? getPlaylistsError;
  Object? addTrackError;
  int _nextId = 1;

  @override
  Future<List<Playlist>> getPlaylists() async {
    getPlaylistsCalls++;
    if (failGetPlaylists) {
      throw getPlaylistsError ?? Exception('getPlaylists failed');
    }
    return List<Playlist>.of(playlists);
  }

  @override
  Future<List<Track>> getPlaylistTracks(String playlistId) async {
    getPlaylistTracksCalls++;
    if (failGetPlaylistTracks) {
      throw Exception('getPlaylistTracks failed');
    }
    return List<Track>.of(playlistTracks);
  }

  String _newId() {
    while (playlists.any((playlist) => playlist.playlistId == 'p$_nextId')) {
      _nextId++;
    }
    return 'p${_nextId++}';
  }

  @override
  Future<Playlist> createPlaylist(String name, String? description) async {
    createCalls.add((name, description));
    if (failCreate) throw Exception('createPlaylist failed');
    final trimmedDescription = description?.trim();
    final playlist = Playlist(
      playlistId: _newId(),
      title: name.trim(),
      description: trimmedDescription == null || trimmedDescription.isEmpty
          ? null
          : trimmedDescription,
      trackCount: 0,
    );
    playlists.insert(0, playlist);
    return playlist;
  }

  final List<(String, String, String?)> updateCalls = [];
  bool failUpdate = false;
  Completer<void>? updateCompleter;

  @override
  Future<void> updatePlaylist(
    String playlistId,
    String name,
    String? description,
  ) async {
    updateCalls.add((playlistId, name, description));
    final gate = updateCompleter;
    if (gate != null) await gate.future;
    if (failUpdate) throw Exception('updatePlaylist failed');
    final index = playlists.indexWhere((p) => p.playlistId == playlistId);
    if (index < 0) return;
    final old = playlists[index];
    final trimmedDescription = description?.trim();
    playlists[index] = Playlist(
      playlistId: old.playlistId,
      title: name.trim(),
      description: trimmedDescription == null || trimmedDescription.isEmpty
          ? null
          : trimmedDescription,
      thumbnailUrl: old.thumbnailUrl,
      trackCount: old.trackCount,
      isOwner: old.isOwner,
    );
  }

  @override
  Future<void> deletePlaylist(String playlistId) async {
    deleteCalls.add(playlistId);
    if (failDelete) throw Exception('deletePlaylist failed');
    playlists.removeWhere((playlist) => playlist.playlistId == playlistId);
  }

  @override
  Future<void> addTrack(String playlistId, String trackId) async {
    addTrackCalls.add((playlistId, trackId));
    if (failAddTrack) throw addTrackError ?? Exception('addTrack failed');
    final track = catalog[trackId];
    if (track != null &&
        !playlistTracks.any((entry) => entry.videoId == trackId)) {
      playlistTracks.add(track);
    }
  }

  @override
  Future<void> removeTrack(String playlistId, String trackId) async {
    removeTrackCalls.add((playlistId, trackId));
    if (failRemoveTrack) throw Exception('removeTrack failed');
    playlistTracks.removeWhere((entry) => entry.videoId == trackId);
  }

  @override
  Future<void> reorderTracks(
    String playlistId,
    List<String> orderedTrackIds,
  ) async {
    reorderCalls.add((playlistId, List<String>.of(orderedTrackIds)));
    final gate = reorderCompleter;
    if (gate != null) await gate.future;
    if (failReorder) throw Exception('reorderTracks failed');
    final byId = {for (final track in playlistTracks) track.videoId: track};
    playlistTracks = [
      for (final id in orderedTrackIds)
        if (byId[id] != null) byId[id]!,
    ];
  }
}

class FakeHistoryRepository implements HistoryRepository {
  final List<String> recorded = [];
  List<HistoryEntry> entries = [];
  bool failGetRecent = false;
  Object? getRecentError;
  int getRecentCalls = 0;
  Completer<void>? blockNextGetRecent;

  @override
  Future<void> recordPlay(String trackId) async {
    recorded.add(trackId);
  }

  @override
  Future<List<HistoryEntry>> getRecent({int limit = 100}) async {
    getRecentCalls++;
    final gate = blockNextGetRecent;
    if (gate != null) {
      blockNextGetRecent = null;
      await gate.future;
    }
    if (failGetRecent) {
      throw getRecentError ?? Exception('getRecent failed');
    }
    return List<HistoryEntry>.of(entries);
  }
}
