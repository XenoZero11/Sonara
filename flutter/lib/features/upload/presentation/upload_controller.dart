import 'package:flutter/foundation.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/errors/friendly_error.dart';
import '../../../core/utils/formatters.dart';
import '../../library/domain/track.dart';
import '../../library/domain/track_repository.dart';
import '../domain/media_file_reader.dart';
import '../domain/upload_track_input.dart';

const Object _unset = Object();

class UploadState {
  const UploadState({
    this.hasAudio = false,
    this.fileName,
    this.durationMs = 0,
    this.title = '',
    this.artist = '',
    this.album = '',
    this.hasCover = false,
    this.coverName,
    this.isUploading = false,
    this.error,
    this.isUploaded = false,
  });

  final bool hasAudio;
  final String? fileName;
  final int durationMs;
  final String title;
  final String artist;
  final String album;
  final bool hasCover;
  final String? coverName;
  final bool isUploading;
  final String? error;
  final bool isUploaded;

  UploadState copyWith({
    bool? hasAudio,
    Object? fileName = _unset,
    int? durationMs,
    String? title,
    String? artist,
    String? album,
    bool? hasCover,
    Object? coverName = _unset,
    bool? isUploading,
    Object? error = _unset,
    bool? isUploaded,
  }) {
    return UploadState(
      hasAudio: hasAudio ?? this.hasAudio,
      fileName: identical(fileName, _unset)
          ? this.fileName
          : fileName as String?,
      durationMs: durationMs ?? this.durationMs,
      title: title ?? this.title,
      artist: artist ?? this.artist,
      album: album ?? this.album,
      hasCover: hasCover ?? this.hasCover,
      coverName: identical(coverName, _unset)
          ? this.coverName
          : coverName as String?,
      isUploading: isUploading ?? this.isUploading,
      error: identical(error, _unset) ? this.error : error as String?,
      isUploaded: isUploaded ?? this.isUploaded,
    );
  }
}

class UploadController extends ChangeNotifier {
  UploadController({required this.reader, required this.trackRepository});

  final MediaFileReader reader;
  final TrackRepository trackRepository;

  UploadState _state = const UploadState();
  PickedAudio? _pickedAudio;
  PickedImage? _pickedCover;
  bool _disposed = false;

  UploadState get state => _state;

  bool get canUpload =>
      _state.hasAudio &&
      _state.title.trim().isNotEmpty &&
      !_state.isUploading;

  void _notify() {
    if (!_disposed) notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }

  Future<void> pickAudio() async {
    try {
      final audio = await reader.pickAudio();
      if (audio == null) return;
      _pickedAudio = audio;
      final nextTitle = _state.title.trim().isEmpty
          ? defaultTitleFromFileName(audio.fileName)
          : _state.title;
      _state = _state.copyWith(
        hasAudio: true,
        fileName: audio.fileName,
        durationMs: audio.durationMs,
        title: nextTitle,
        error: null,
      );
    } catch (error) {
      _state = _state.copyWith(
        error: error is AppException
            ? error.message
            : 'Could not read that audio file.',
      );
    } finally {
      _notify();
    }
  }

  Future<void> pickCover() async {
    try {
      final cover = await reader.pickCover();
      if (cover == null) return;
      _pickedCover = cover;
      _state = _state.copyWith(
        hasCover: true,
        coverName: 'cover.${cover.extension}',
        error: null,
      );
    } catch (error) {
      _state = _state.copyWith(
        error: error is AppException
            ? error.message
            : 'Could not read that cover image.',
      );
    } finally {
      _notify();
    }
  }

  void setTitle(String value) {
    _state = _state.copyWith(title: value);
    _notify();
  }

  void setArtist(String value) {
    _state = _state.copyWith(artist: value);
    _notify();
  }

  void setAlbum(String value) {
    _state = _state.copyWith(album: value);
    _notify();
  }

  void dismissError() {
    _state = _state.copyWith(error: null);
    _notify();
  }

  Future<Track?> upload() async {
    if (_state.isUploading ||
        !_state.hasAudio ||
        _state.title.trim().isEmpty) {
      return null;
    }
    _state = _state.copyWith(isUploading: true, error: null);
    _notify();
    try {
      final title = _state.title.trim();
      final artist = _state.artist.trim();
      final album = _state.album.trim();
      final track = await trackRepository.uploadTrack(
        UploadTrackInput(
          title: title,
          artist: artist.isEmpty ? null : artist,
          album: album.isEmpty ? null : album,
          durationMs: _state.durationMs,
          audioBytes: _pickedAudio!.bytes,
          coverBytes: _pickedCover?.bytes,
          coverExtension: _pickedCover?.extension,
        ),
      );
      _state = _state.copyWith(isUploading: false, isUploaded: true);
      return track;
    } catch (error) {
      _state = _state.copyWith(
        isUploading: false,
        error: error is AppException
            ? error.message
            : friendlyErrorMessage(error, fallback: 'Upload failed.'),
      );
      return null;
    } finally {
      _notify();
    }
  }
}
