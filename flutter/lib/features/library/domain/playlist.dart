/// A playlist row: library list and detail header share this shape.
///
/// [isOwner] matters to the UI because only an owned playlist can be edited;
/// the server also rejects track edits on playlists it does not own.
class Playlist {
  const Playlist({
    required this.playlistId,
    required this.title,
    this.description,
    this.thumbnailUrl,
    this.trackCount = 0,
    this.isOwner = true,
  });

  final String playlistId;
  final String title;
  final String? description;
  final String? thumbnailUrl;
  final int trackCount;
  final bool isOwner;
}
