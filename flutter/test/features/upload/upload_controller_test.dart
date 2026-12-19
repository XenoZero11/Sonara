import 'dart:async';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/upload/domain/media_file_reader.dart';
import 'package:sonara/features/upload/presentation/upload_controller.dart';

import '../player/support/player_fakes.dart';
import 'support/upload_fakes.dart';

void main() {
  late FakeMediaFileReader reader;
  late FakeTrackRepository repo;
  late UploadController controller;

  setUp(() {
    reader = FakeMediaFileReader();
    repo = FakeTrackRepository();
    controller = UploadController(reader: reader, trackRepository: repo);
  });

  tearDown(() {
    controller.dispose();
  });

  test('pickAudio fills file name, duration, and default title only when title blank', () async {
    reader.audio = fakePickedAudio(
      fileName: 'My Song.mp3',
      durationMs: 212000,
      bytes: [1],
    );
    await controller.pickAudio();

    expect(controller.state.hasAudio, isTrue);
    expect(controller.state.fileName, 'My Song.mp3');
    expect(controller.state.durationMs, 212000);
    expect(controller.state.title, 'My Song');
    expect(controller.state.error, isNull);

    controller.setTitle('Custom');
    reader.audio = fakePickedAudio(
      fileName: 'Other File.mp3',
      durationMs: 99000,
      bytes: [2],
    );
    await controller.pickAudio();

    expect(controller.state.fileName, 'Other File.mp3');
    expect(controller.state.durationMs, 99000);
    expect(controller.state.title, 'Custom');
  });

  test('pickAudio cancel and failure keep state and set readable error', () async {
    reader.audio = null;
    await controller.pickAudio();
    expect(controller.state.hasAudio, isFalse);
    expect(controller.state.fileName, isNull);
    expect(controller.state.error, isNull);

    reader.audioError = true;
    await controller.pickAudio();
    expect(controller.state.hasAudio, isFalse);
    expect(controller.state.fileName, isNull);
    expect(controller.state.error, 'Could not read that audio file.');

    reader.audioError = const ValidationException('Audio file is empty');
    await controller.pickAudio();
    expect(controller.state.hasAudio, isFalse);
    expect(controller.state.error, 'Audio file is empty');
  });

  test('pickCover stores cover.png name and failure sets Could not read that cover image.', () async {
    reader.cover = fakePickedImage(extension: 'png', bytes: [2]);
    await controller.pickCover();

    expect(controller.state.hasCover, isTrue);
    expect(controller.state.coverName, 'cover.png');
    expect(controller.state.error, isNull);

    reader.coverError = true;
    await controller.pickCover();
    expect(controller.state.error, 'Could not read that cover image.');
    expect(controller.state.hasCover, isTrue);
    expect(controller.state.coverName, 'cover.png');

    final validationReader = FakeMediaFileReader()
      ..coverError = const ValidationException('Cover image is empty');
    final validationController = UploadController(
      reader: validationReader,
      trackRepository: repo,
    );
    addTearDown(validationController.dispose);
    await validationController.pickCover();
    expect(validationController.state.hasCover, isFalse);
    expect(validationController.state.error, 'Cover image is empty');
  });

  test('canUpload requires audio, nonblank title, and not uploading', () async {
    expect(controller.canUpload, isFalse);

    reader.audio = fakePickedAudio(fileName: 'Song.mp3', durationMs: 1000);
    await controller.pickAudio();
    expect(controller.canUpload, isTrue);

    controller.setTitle('   ');
    expect(controller.canUpload, isFalse);

    controller.setTitle('Song');
    expect(controller.canUpload, isTrue);

    repo.uploadCompleter = Completer<void>();
    final pending = controller.upload();
    expect(controller.state.isUploading, isTrue);
    expect(controller.canUpload, isFalse);

    repo.uploadCompleter!.complete();
    await pending;
    expect(controller.state.isUploading, isFalse);
    expect(controller.canUpload, isTrue);
  });

  test('upload guard ignores double submit while uploading', () async {
    reader.audio = fakePickedAudio(fileName: 'My Song.mp3', durationMs: 212000);
    await controller.pickAudio();
    final completer = Completer<void>();
    const track = Track(videoId: 'v1', title: 'My Song');
    repo
      ..uploadResult = track
      ..uploadCompleter = completer;

    final first = controller.upload();
    final second = controller.upload();

    expect(controller.state.isUploading, isTrue);
    expect(await second, isNull);
    expect(repo.uploadCalls, hasLength(1));

    completer.complete();
    expect(await first, same(track));
    expect(controller.state.isUploaded, isTrue);
    expect(controller.state.isUploading, isFalse);
  });

  test('upload sends trimmed fields and sets isUploaded', () async {
    reader.audio = fakePickedAudio(
      fileName: 'My Song.mp3',
      durationMs: 212000,
      bytes: [1, 2, 3],
    );
    await controller.pickAudio();
    controller.setTitle('  Song  ');
    controller.setArtist(' A ');
    controller.setAlbum('   ');
    reader.cover = fakePickedImage(extension: 'png', bytes: [9, 8]);
    await controller.pickCover();

    final track = await controller.upload();

    expect(track, isNotNull);
    expect(repo.uploadCalls, hasLength(1));
    final input = repo.uploadCalls.single;
    expect(input.title, 'Song');
    expect(input.artist, 'A');
    expect(input.album, isNull);
    expect(input.durationMs, 212000);
    expect(input.audioBytes, Uint8List.fromList([1, 2, 3]));
    expect(input.coverBytes, Uint8List.fromList([9, 8]));
    expect(input.coverExtension, 'png');
    expect(controller.state.isUploaded, isTrue);
    expect(controller.state.isUploading, isFalse);
  });

  test('upload trims album and sends null for blank artist and no cover', () async {
    reader.audio = fakePickedAudio(fileName: 'Song.mp3', durationMs: 1000);
    await controller.pickAudio();
    controller.setArtist('   ');
    controller.setAlbum('  Album X  ');

    await controller.upload();

    final input = repo.uploadCalls.single;
    expect(input.title, 'Song');
    expect(input.artist, isNull);
    expect(input.album, 'Album X');
    expect(input.coverBytes, isNull);
    expect(input.coverExtension, isNull);
  });

  test('upload failure sets Upload failed. and keeps input for retry', () async {
    reader.audio = fakePickedAudio(fileName: 'Retry.mp3', durationMs: 1000);
    await controller.pickAudio();
    repo.failUpload = true;

    expect(await controller.upload(), isNull);
    expect(controller.state.error, 'Upload failed.');
    expect(controller.state.isUploaded, isFalse);
    expect(controller.state.isUploading, isFalse);
    expect(controller.state.fileName, 'Retry.mp3');
    expect(controller.state.durationMs, 1000);
    expect(controller.state.title, 'Retry');
    expect(controller.state.hasAudio, isTrue);

    repo.failUpload = false;
    final track = await controller.upload();
    expect(track, isNotNull);
    expect(controller.state.error, isNull);
    expect(controller.state.isUploaded, isTrue);
    expect(repo.uploadCalls, hasLength(2));
  });

  test('upload surfaces AppException message', () async {
    reader.audio = fakePickedAudio(fileName: 'Song.mp3', durationMs: 1000);
    await controller.pickAudio();
    repo
      ..failUpload = true
      ..uploadError = const ValidationException('Title is required');

    expect(await controller.upload(), isNull);
    expect(controller.state.error, 'Title is required');
    expect(controller.state.isUploaded, isFalse);
  });

  test('normalizeCoverExtension maps jpg/jpeg/png/webp and defaults others', () {
    expect(normalizeCoverExtension('photo.JPEG'), 'jpg');
    expect(normalizeCoverExtension('a.png'), 'png');
    expect(normalizeCoverExtension('a.webp'), 'webp');
    expect(normalizeCoverExtension('a.gif'), 'jpg');
    expect(normalizeCoverExtension(null), 'jpg');
    expect(normalizeCoverExtension('photo.jpg'), 'jpg');
    expect(normalizeCoverExtension('photo.Jpeg'), 'jpg');
    expect(normalizeCoverExtension('C:\\covers\\Art.WEBP'), 'webp');
    expect(normalizeCoverExtension('PNG'), 'png');
    expect(normalizeCoverExtension(''), 'jpg');
  });

  test('upload size limits are 50 MB and 5 MB', () {
    expect(kMaxAudioBytes, 50 * 1024 * 1024);
    expect(kMaxCoverBytes, 5 * 1024 * 1024);
  });
}
