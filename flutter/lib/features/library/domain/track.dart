import '../../../core/utils/formatters.dart';

const Object _unset = Object();

/// A track as the rest of the app thinks of it.
///
/// Deliberately flat: the cache, search rows and now-playing bar only ever
/// need one artist name and one album name.
///
/// [setVideoId] identifies the row *within a playlist*, so it is only set for
/// tracks that came from a playlist and is what the reorder/remove calls need.
///
/// [audioPath] and [coverPath] point at files in the app's private storage
/// (Supabase Storage object paths for user-uploaded tracks).
class Track {
  const Track({
    required this.videoId,
    required this.title,
    this.artist = '',
    this.album,
    this.durationMs = 0,
    this.thumbnailUrl,
    this.isLiked = false,
    this.setVideoId,
    this.audioPath,
    this.coverPath,
    this.ownerId,
  });

  final String videoId;
  final String title;
  final String artist;
  final String? album;
  final int durationMs;
  final String? thumbnailUrl;
  final bool isLiked;
  final String? setVideoId;
  final String? audioPath;
  final String? coverPath;
  final String? ownerId;

  /// `3:32` — what the list rows show.
  String get durationLabel => formatDuration(durationMs);

  /// Returns a copy with the provided fields replaced.
  ///
  /// Nullable fields can be cleared by explicitly passing `null`; omitting
  /// them preserves the current value.
  Track copyWith({
    String? videoId,
    String? title,
    String? artist,
    Object? album = _unset,
    int? durationMs,
    Object? thumbnailUrl = _unset,
    bool? isLiked,
    Object? setVideoId = _unset,
    Object? audioPath = _unset,
    Object? coverPath = _unset,
    Object? ownerId = _unset,
  }) {
    return Track(
      videoId: videoId ?? this.videoId,
      title: title ?? this.title,
      artist: artist ?? this.artist,
      album: identical(album, _unset) ? this.album : album as String?,
      durationMs: durationMs ?? this.durationMs,
      thumbnailUrl: identical(thumbnailUrl, _unset)
          ? this.thumbnailUrl
          : thumbnailUrl as String?,
      isLiked: isLiked ?? this.isLiked,
      setVideoId: identical(setVideoId, _unset)
          ? this.setVideoId
          : setVideoId as String?,
      audioPath: identical(audioPath, _unset)
          ? this.audioPath
          : audioPath as String?,
      coverPath: identical(coverPath, _unset)
          ? this.coverPath
          : coverPath as String?,
      ownerId: identical(ownerId, _unset) ? this.ownerId : ownerId as String?,
    );
  }
}
