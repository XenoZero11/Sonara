import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/core/theme/app_theme_data.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/upload/presentation/upload_providers.dart';
import 'package:sonara/features/upload/presentation/upload_screen.dart';

import '../player/support/player_fakes.dart';
import 'support/upload_fakes.dart';

void main() {
  late FakeMediaFileReader reader;
  late FakeTrackRepository repo;

  setUp(() {
    reader = FakeMediaFileReader();
    repo = FakeTrackRepository();
  });

  Future<void> pumpUpload(WidgetTester tester) async {
    tester.view.physicalSize = const Size(390 * 3, 844 * 3);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          mediaFileReaderProvider.overrideWithValue(reader),
          trackRepositoryProvider.overrideWithValue(repo),
        ],
        child: MaterialApp(
          theme: buildThemeData(AppTheme.youtubeMusic),
          initialRoute: '/upload',
          routes: {
            '/': (_) =>
                const Scaffold(body: Center(child: Text('Library home'))),
            '/upload': (_) => const UploadScreen(),
          },
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  testWidgets('submit disabled until an audio file is picked', (tester) async {
    await pumpUpload(tester);

    final submitFinder = find.byKey(const Key('upload-submit'));
    expect(submitFinder, findsOneWidget);
    expect(tester.widget<FilledButton>(submitFinder).onPressed, isNull);
    expect(find.text('Choose MP3'), findsOneWidget);
    expect(find.text('Choose cover (optional)'), findsOneWidget);
    expect(find.text('Judul'), findsOneWidget);
    expect(find.text('Artis'), findsOneWidget);
    expect(find.text('Album'), findsOneWidget);

    reader.audio = fakePickedAudio(
      fileName: 'Song.mp3',
      durationMs: 65000,
      bytes: [1],
    );
    await tester.tap(find.byKey(const Key('pick-audio-button')));
    await tester.pumpAndSettle();

    expect(tester.widget<FilledButton>(submitFinder).onPressed, isNotNull);
    expect(find.text('Song.mp3'), findsOneWidget);

    await tester.enterText(find.byKey(const Key('upload-title')), '   ');
    await tester.pump();
    expect(tester.widget<FilledButton>(submitFinder).onPressed, isNull);
  });

  testWidgets(
    'picking audio shows name, duration, and default title; picking cover shows cover.png',
    (tester) async {
      await pumpUpload(tester);

      reader.audio = fakePickedAudio(
        fileName: 'My Song.mp3',
        durationMs: 212000,
        bytes: [1],
      );
      await tester.tap(find.byKey(const Key('pick-audio-button')));
      await tester.pumpAndSettle();

      expect(
        tester
            .widget<Text>(find.byKey(const Key('upload-file-name')))
            .data,
        'My Song.mp3',
      );
      expect(
        tester.widget<Text>(find.byKey(const Key('upload-duration'))).data,
        '3:32',
      );
      expect(
        tester
            .widget<TextField>(find.byKey(const Key('upload-title')))
            .controller!
            .text,
        'My Song',
      );

      reader.cover = fakePickedImage(extension: 'png', bytes: [2]);
      await tester.tap(find.byKey(const Key('pick-cover-button')));
      await tester.pumpAndSettle();

      expect(
        tester
            .widget<Text>(find.byKey(const Key('upload-cover-name')))
            .data,
        'cover.png',
      );
    },
  );

  testWidgets('successful upload sends input and pops back to Library', (
    tester,
  ) async {
    await pumpUpload(tester);
    reader.audio = fakePickedAudio(
      fileName: 'My Song.mp3',
      durationMs: 212000,
      bytes: [1, 2, 3],
    );
    reader.cover = fakePickedImage(extension: 'png', bytes: [4, 5]);

    await tester.tap(find.byKey(const Key('pick-audio-button')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('pick-cover-button')));
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const Key('upload-title')),
      '  New Title  ',
    );
    await tester.enterText(
      find.byKey(const Key('upload-artist')),
      '  Artist One  ',
    );
    await tester.enterText(
      find.byKey(const Key('upload-album')),
      '  Album One  ',
    );
    await tester.pump();

    await tester.tap(find.byKey(const Key('upload-submit')));
    await tester.pumpAndSettle();

    expect(repo.uploadCalls, hasLength(1));
    final input = repo.uploadCalls.single;
    expect(input.title, 'New Title');
    expect(input.artist, 'Artist One');
    expect(input.album, 'Album One');
    expect(input.durationMs, 212000);
    expect(input.audioBytes, [1, 2, 3]);
    expect(input.coverBytes, [4, 5]);
    expect(input.coverExtension, 'png');
    expect(find.text('Library home'), findsOneWidget);
    expect(find.byType(UploadScreen), findsNothing);
  });

  testWidgets('failure shows error text and Dismiss clears it', (tester) async {
    repo.failUpload = true;
    await pumpUpload(tester);
    reader.audio = fakePickedAudio(
      fileName: 'My Song.mp3',
      durationMs: 212000,
      bytes: [1],
    );

    await tester.tap(find.byKey(const Key('pick-audio-button')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('upload-submit')));
    await tester.pumpAndSettle();

    expect(find.byKey(const Key('upload-error')), findsOneWidget);
    expect(find.text('Upload failed.'), findsOneWidget);
    expect(find.byType(UploadScreen), findsOneWidget);
    expect(find.text('Library home'), findsNothing);
    expect(
      tester
          .widget<FilledButton>(find.byKey(const Key('upload-submit')))
          .onPressed,
      isNotNull,
    );

    await tester.tap(find.byKey(const Key('upload-dismiss')));
    await tester.pumpAndSettle();

    expect(find.byKey(const Key('upload-error')), findsNothing);
    expect(find.text('Upload failed.'), findsNothing);
    expect(
      tester
          .widget<TextField>(find.byKey(const Key('upload-title')))
          .controller!
          .text,
      'My Song',
    );
  });

  testWidgets('while uploading submit shows spinner and is disabled', (
    tester,
  ) async {
    final completer = Completer<void>();
    repo.uploadCompleter = completer;
    await pumpUpload(tester);
    reader.audio = fakePickedAudio(
      fileName: 'My Song.mp3',
      durationMs: 212000,
      bytes: [1],
    );

    await tester.tap(find.byKey(const Key('pick-audio-button')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('upload-submit')));
    await tester.pump();

    final submitFinder = find.byKey(const Key('upload-submit'));
    expect(tester.widget<FilledButton>(submitFinder).onPressed, isNull);
    expect(
      find.descendant(
        of: submitFinder,
        matching: find.byType(CircularProgressIndicator),
      ),
      findsOneWidget,
    );
    expect(
      tester
          .widget<FilledButton>(find.byKey(const Key('pick-audio-button')))
          .onPressed,
      isNull,
    );
    expect(
      tester
          .widget<OutlinedButton>(find.byKey(const Key('pick-cover-button')))
          .onPressed,
      isNull,
    );
    expect(repo.uploadCalls, hasLength(1));

    completer.complete();
    await tester.pumpAndSettle();

    expect(find.text('Library home'), findsOneWidget);
    expect(find.byType(UploadScreen), findsNothing);
  });
}
