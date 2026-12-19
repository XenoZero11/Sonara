import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart' hide RepeatMode;
import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/core/theme/app_theme_data.dart';
import 'package:sonara/features/history/presentation/history_providers.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/player/domain/playback_models.dart';
import 'package:sonara/features/player/presentation/now_playing_screen.dart';
import 'package:sonara/features/player/presentation/player_providers.dart';
import 'package:sonara/features/player/presentation/queue_sheet.dart';

import 'support/player_fakes.dart';

Track track(
  String id, {
  int durationMs = 100000,
  bool isLiked = false,
  String? thumbnailUrl,
}) {
  return Track(
    videoId: id,
    title: 'Track $id',
    artist: 'Artist $id',
    durationMs: durationMs,
    thumbnailUrl: thumbnailUrl,
    isLiked: isLiked,
  );
}

void main() {
  late FakePlaybackEngine engine;
  late FakeTrackRepository trackRepo;
  late FakeHistoryRepository history;

  setUp(() {
    engine = FakePlaybackEngine();
    trackRepo = FakeTrackRepository();
    history = FakeHistoryRepository();
  });

  tearDown(() async {
    await engine.dispose();
  });

  Future<ProviderContainer> pump(
    WidgetTester tester, {
    Size size = const Size(390, 844),
  }) async {
    tester.view.physicalSize = Size(size.width * 3, size.height * 3);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          playbackEngineProvider.overrideWithValue(engine),
          trackRepositoryProvider.overrideWithValue(trackRepo),
          historyRepositoryProvider.overrideWithValue(history),
        ],
        child: MaterialApp(
          theme: buildThemeData(AppTheme.youtubeMusic),
          home: const NowPlayingScreen(),
        ),
      ),
    );
    await tester.pump();
    return ProviderScope.containerOf(
      tester.element(find.byType(NowPlayingScreen)),
      listen: false,
    );
  }

  testWidgets('empty state shows Nothing playing and hint', (tester) async {
    await pump(tester);

    expect(find.text('Now Playing'), findsOneWidget);
    expect(find.text('Nothing playing'), findsOneWidget);
    expect(find.text('Pick a song from your library'), findsOneWidget);
    expect(find.byKey(const Key('queue-button')), findsOneWidget);
    expect(find.byKey(const Key('now-playing-scroll')), findsNothing);
  });

  testWidgets(
    'active track renders title, artist, like and toggles play/pause',
    (tester) async {
      final container = await pump(tester);
      final a = track('a');
      final b = track('b');
      await container
          .read(playerControllerProvider.notifier)
          .playTrack(a, queue: [a, b]);
      await tester.pump();

      expect(find.text('Now Playing'), findsOneWidget);
      expect(find.text('Track a'), findsOneWidget);
      expect(find.text('Artist a'), findsOneWidget);
      expect(find.byKey(const Key('now-playing-artwork')), findsOneWidget);
      expect(find.byKey(const Key('like-button')), findsOneWidget);
      expect(
        find.descendant(
          of: find.byKey(const Key('now-playing-artwork')),
          matching: find.byIcon(Icons.music_note),
        ),
        findsOneWidget,
      );
      expect(engine.playCalls, 1);
      expect(
        find.descendant(
          of: find.byKey(const Key('play-pause-button')),
          matching: find.byIcon(Icons.pause_circle_filled),
        ),
        findsOneWidget,
      );

      await tester.tap(find.byKey(const Key('play-pause-button')));
      await tester.pump();
      expect(engine.pauseCalls, 1);
      expect(container.read(playerControllerProvider).isPlaying, isFalse);
      expect(
        find.descendant(
          of: find.byKey(const Key('play-pause-button')),
          matching: find.byIcon(Icons.play_circle_filled),
        ),
        findsOneWidget,
      );

      await tester.tap(find.byKey(const Key('play-pause-button')));
      await tester.pump();
      expect(engine.playCalls, 2);
      expect(container.read(playerControllerProvider).isPlaying, isTrue);
      expect(
        find.descendant(
          of: find.byKey(const Key('play-pause-button')),
          matching: find.byIcon(Icons.pause_circle_filled),
        ),
        findsOneWidget,
      );
    },
  );

  testWidgets('next/previous/shuffle/repeat controls drive controller state', (
    tester,
  ) async {
    final container = await pump(tester);
    final a = track('a');
    final b = track('b');
    await container
        .read(playerControllerProvider.notifier)
        .playTrack(a, queue: [a, b]);
    await tester.pump();

    await tester.tap(find.byKey(const Key('next-button')));
    await tester.pumpAndSettle();
    expect(engine.playIndexCalls.last, 1);
    expect(container.read(playerControllerProvider).currentIndex, 1);

    await tester.tap(find.byKey(const Key('previous-button')));
    await tester.pumpAndSettle();
    expect(engine.playIndexCalls.last, 0);
    expect(container.read(playerControllerProvider).currentIndex, 0);

    await tester.tap(find.byKey(const Key('shuffle-button')));
    await tester.pumpAndSettle();
    expect(container.read(playerControllerProvider).shuffle, isTrue);
    final shuffleIcon = tester.widget<Icon>(
      find.descendant(
        of: find.byKey(const Key('shuffle-button')),
        matching: find.byType(Icon),
      ),
    );
    expect(
      shuffleIcon.color,
      Theme.of(tester.element(find.byType(NowPlayingScreen)))
          .colorScheme
          .primary,
    );

    final before = engine.loopModeCalls.length;
    await tester.tap(find.byKey(const Key('repeat-button')));
    await tester.pump();
    expect(container.read(playerControllerProvider).repeatMode, RepeatMode.all);
    expect(
      find.descendant(
        of: find.byKey(const Key('repeat-button')),
        matching: find.byIcon(Icons.repeat),
      ),
      findsOneWidget,
    );

    await tester.tap(find.byKey(const Key('repeat-button')));
    await tester.pump();
    expect(container.read(playerControllerProvider).repeatMode, RepeatMode.one);
    expect(
      find.descendant(
        of: find.byKey(const Key('repeat-button')),
        matching: find.byIcon(Icons.repeat_one),
      ),
      findsOneWidget,
    );

    await tester.tap(find.byKey(const Key('repeat-button')));
    await tester.pump();
    expect(
      container.read(playerControllerProvider).repeatMode,
      RepeatMode.none,
    );
    expect(
      find.descendant(
        of: find.byKey(const Key('repeat-button')),
        matching: find.byIcon(Icons.repeat),
      ),
      findsOneWidget,
    );
    expect(engine.loopModeCalls.sublist(before), [
      RepeatMode.all,
      RepeatMode.one,
      RepeatMode.none,
    ]);
  });

  testWidgets('like button calls setLiked and toggles icon', (tester) async {
    final container = await pump(tester);
    final a = track('a');
    await container.read(playerControllerProvider.notifier).playTrack(a);
    await tester.pump();

    expect(
      find.descendant(
        of: find.byKey(const Key('like-button')),
        matching: find.byIcon(Icons.favorite_border),
      ),
      findsOneWidget,
    );

    await tester.tap(find.byKey(const Key('like-button')));
    await tester.pump();

    expect(trackRepo.setLikedCalls.single, ('a', true));
    expect(container.read(playerControllerProvider).track!.isLiked, isTrue);
    expect(
      find.descendant(
        of: find.byKey(const Key('like-button')),
        matching: find.byIcon(Icons.favorite),
      ),
      findsOneWidget,
    );
  });

  testWidgets('seek drag uses local scrub value and seeks clamped on release', (
    tester,
  ) async {
    final container = await pump(tester);
    final a = track('a', durationMs: 100000);
    await container.read(playerControllerProvider.notifier).playTrack(a);
    await tester.pump();
    engine.emitDuration(const Duration(milliseconds: 100000));
    await tester.pump();

    final sliderFinder = find.byKey(const Key('seek-slider'));
    expect(sliderFinder, findsOneWidget);
    expect(
      tester.widget<Slider>(sliderFinder).onChanged,
      isNotNull,
      reason: 'seek slider is enabled once duration is known',
    );

    final gesture = await tester.startGesture(tester.getCenter(sliderFinder));
    await gesture.moveBy(const Offset(120, 0));
    await tester.pump();

    final scrubValue = tester.widget<Slider>(sliderFinder).value;
    expect(scrubValue, greaterThan(0));
    expect(container.read(playerControllerProvider).positionMs, 0);
    expect(engine.seekCalls, isEmpty);

    await gesture.moveBy(const Offset(2000, 0));
    await tester.pump();
    expect(tester.widget<Slider>(sliderFinder).value, 100000);
    expect(engine.seekCalls, isEmpty);

    await gesture.up();
    await tester.pump();

    expect(engine.seekCalls, isNotEmpty);
    expect(engine.seekCalls.last.inMilliseconds, inInclusiveRange(0, 100000));
    expect(engine.seekCalls.last.inMilliseconds, 100000);
    expect(container.read(playerControllerProvider).positionMs, 100000);
  });

  testWidgets('mute and volume slider update engine volume', (tester) async {
    final container = await pump(tester);
    final a = track('a');
    await container.read(playerControllerProvider.notifier).playTrack(a);
    await tester.pump();

    await tester.tap(find.byKey(const Key('mute-button')));
    await tester.pump();
    expect(engine.volumeCalls.last, 0.0);
    expect(
      find.descendant(
        of: find.byKey(const Key('mute-button')),
        matching: find.byIcon(Icons.volume_off),
      ),
      findsOneWidget,
    );

    await tester.tap(find.byKey(const Key('mute-button')));
    await tester.pump();
    expect(engine.volumeCalls.last, 1.0);
    expect(
      find.descendant(
        of: find.byKey(const Key('mute-button')),
        matching: find.byIcon(Icons.volume_up),
      ),
      findsOneWidget,
    );

    await tester.drag(
      find.byKey(const Key('volume-slider')),
      const Offset(-80, 0),
    );
    await tester.pump();
    expect(engine.volumeCalls.last, inInclusiveRange(0.0, 1.0));
    expect(engine.volumeCalls.last, lessThan(1.0));
  });

  testWidgets(
    'queue sheet lists queue, highlights active, tap plays index and closes',
    (tester) async {
      final container = await pump(tester);
      final a = track('a');
      final b = track('b');
      final c = track('c');
      await container
          .read(playerControllerProvider.notifier)
          .playTrack(b, queue: [a, b, c], index: 1);
      await tester.pump();

      await tester.tap(find.byKey(const Key('queue-button')));
      await tester.pumpAndSettle();

      final sheet = find.byType(QueueSheet);
      expect(sheet, findsOneWidget);
      expect(
        find.descendant(of: sheet, matching: find.text('Queue')),
        findsOneWidget,
      );
      for (final title in ['Track a', 'Track b', 'Track c']) {
        expect(
          find.descendant(of: sheet, matching: find.text(title)),
          findsOneWidget,
        );
      }
      expect(find.byKey(const ValueKey('queue-active-1')), findsOneWidget);
      expect(find.byKey(const ValueKey('queue-active-0')), findsNothing);
      expect(find.byKey(const Key('queue-item-0')), findsOneWidget);
      expect(find.byKey(const Key('queue-item-1')), findsOneWidget);
      expect(find.byKey(const Key('queue-item-2')), findsOneWidget);

      final theme = Theme.of(tester.element(find.byType(QueueSheet)));
      final activeTile = tester.widget<ListTile>(
        find.byKey(const Key('queue-item-1')),
      );
      expect(activeTile.tileColor, theme.colorScheme.primaryContainer);

      await tester.tap(find.byKey(const Key('queue-item-2')));
      await tester.pumpAndSettle();

      expect(engine.playIndexCalls.last, 2);
      expect(container.read(playerControllerProvider).currentIndex, 2);
      expect(find.byType(QueueSheet), findsNothing);
    },
  );

  testWidgets(
    'short landscape/small screen scrolls without overflow and artwork <= 82% width',
    (tester) async {
      final container = await pump(tester, size: const Size(320, 480));
      final a = track('a');
      await container.read(playerControllerProvider.notifier).playTrack(a);
      await tester.pumpAndSettle();

      expect(tester.takeException(), isNull);
      final artworkSize = tester.getSize(
        find.byKey(const Key('now-playing-artwork')),
      );
      expect(artworkSize.width, lessThanOrEqualTo(0.82 * 320 + 0.5));
      expect(artworkSize.width, artworkSize.height);
      expect(find.byKey(const Key('now-playing-scroll')), findsOneWidget);

      await tester.drag(
        find.byKey(const Key('now-playing-scroll')),
        const Offset(0, -200),
      );
      await tester.pump();
      expect(tester.takeException(), isNull);
      expect(find.byKey(const Key('volume-slider')), findsOneWidget);
    },
  );

  testWidgets('error shows SnackBar and Dismiss clears error', (tester) async {
    final container = await pump(tester);
    await container.read(playerControllerProvider.notifier).resume();
    await tester.pumpAndSettle();

    expect(find.byType(SnackBar), findsOneWidget);
    expect(find.text('No track loaded'), findsOneWidget);
    expect(find.text('Dismiss'), findsOneWidget);

    await tester.tap(find.text('Dismiss'));
    await tester.pumpAndSettle();
    expect(container.read(playerControllerProvider).error, isNull);
  });
}
