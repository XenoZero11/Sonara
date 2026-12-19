import 'dart:typed_data';

/// Payload for uploading a user-owned track (audio + optional cover) to Supabase
/// Storage and recording it in the user's library.
///
/// The raw [audioBytes] / [coverBytes] stay [Uint8List] here; the data layer is
/// responsible for writing them to storage and mapping the resulting object
/// paths back into `Track.audioPath` / `Track.coverPath`.
class UploadTrackInput {
  const UploadTrackInput({
    required this.title,
    this.artist,
    this.album,
    this.coverExtension,
    required this.durationMs,
    required this.audioBytes,
    this.coverBytes,
  });

  final String title;
  final String? artist;
  final String? album;
  final String? coverExtension;
  final int durationMs;
  final Uint8List audioBytes;
  final Uint8List? coverBytes;
}
