import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/core/theme/app_theme_data.dart';
import 'package:sonara/core/widgets/cover_art.dart';
import 'package:sonara/features/history/domain/history_entry.dart';
import 'package:sonara/features/history/presentation/history_providers.dart';
import 'package:sonara/features/history/presentation/history_screen.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/player/presentation/player_providers.dart';

import '../player/support/player_fakes.dart';

Track track(
  String id, {
  String? title,
  String? artist,
  int durationMs = 100000,
  String? thumbnailUrl,
}) {
  return Track(
    videoId: id,
    title: title ?? 'Track $id',
    artist: artist ?? 'Artist $id',
    durationMs: durationMs,
    thumbnailUrl: thumbnailUrl,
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

  Future<ProviderContainer> pumpHistory(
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
          home: const HistoryScreen(),
        ),
      ),
    );
    await tester.pumpAndSettle();
    return ProviderScope.containerOf(
      tester.element(find.byType(HistoryScreen)),
      listen: false,
    );
  }

  testWidgets('empty state shows No plays yet. Play a song from your library.', (
    tester,
  ) async {
    await pumpHistory(tester);

    expect(find.text('History'), findsOneWidget);
    expect(
      find.text('No plays yet. Play a song from your library.'),
      findsOneWidget,
    );
    expect(history.getRecentCalls, 1);
  });

  testWidgets('rows show title, artist, formatted timestamp, duration', (
    tester,
  ) async {
    history.entries = [
      HistoryEntry(
        track: track(
          'a',
          title: 'First Song',
          artist: 'Artist One',
          durationMs: 225000,
          thumbnailUrl: 'https://example.com/a.jpg',
        ),
        playedAt: '2026-12-18T10:30:45',
      ),
      HistoryEntry(
        track: track('b', title: 'Second Song', artist: 'Artist Two'),
        playedAt: '2026-12-17T09:05:00',
      ),
    ];

    await pumpHistory(tester);

    expect(find.byKey(const Key('history-row-0')), findsOneWidget);
    expect(find.byKey(const Key('history-row-1')), findsOneWidget);
    expect(find.text('First Song'), findsOneWidget);
    expect(find.text('Artist One'), findsOneWidget);
    expect(find.text('3:45'), findsOneWidget);
    expect(find.text('2026-12-18 10:30'), findsOneWidget);
    expect(find.text('Second Song'), findsOneWidget);
    expect(find.text('Artist Two'), findsOneWidget);
    expect(find.text('1:40'), findsOneWidget);
    expect(find.text('2026-12-17 09:05'), findsOneWidget);
    expect(find.byType(CoverArt), findsNWidgets(2));

    final titleText = tester.widget<Text>(find.text('First Song'));
    expect(titleText.maxLines, 1);
    expect(titleText.overflow, TextOverflow.ellipsis);
    final artistText = tester.widget<Text>(find.text('Artist One'));
    expect(artistText.maxLines, 1);
    expect(artistText.overflow, TextOverflow.ellipsis);
  });

  testWidgets('tap row plays with history order as queue at tapped index', (
    tester,
  ) async {
    history.entries = [
      HistoryEntry(track: track('a'), playedAt: '2026-12-18T10:30:00'),
      HistoryEntry(track: track('b'), playedAt: '2026-12-18T10:00:00'),
      HistoryEntry(track: track('c'), playedAt: '2026-12-18T09:30:00'),
    ];
    final container = await pumpHistory(tester);

    await tester.tap(find.byKey(const Key('history-row-1')));
    await tester.pumpAndSettle();

    final state = container.read(playerControllerProvider);
    expect(state.track!.videoId, 'b');
    expect(state.queue.map((t) => t.videoId), ['a', 'b', 'c']);
    expect(state.currentIndex, 1);
    expect(engine.playCalls, 1);
    expect(engine.setQueueCalls.last.initialIndex, 1);
    expect(engine.setQueueCalls.last.items.map((i) => i.trackId), [
      'a',
      'b',
      'c',
    ]);
  });

  testWidgets('error shows Could not load your history. and Retry reloads', (
    tester,
  ) async {
    history
      ..entries = [
        HistoryEntry(track: track('a'), playedAt: '2026-12-18T10:30:00'),
      ]
      ..failGetRecent = true;
    await pumpHistory(tester);

    expect(find.text('Could not load your history.'), findsOneWidget);
    expect(find.widgetWithText(FilledButton, 'Retry'), findsOneWidget);
    expect(find.byKey(const Key('history-row-0')), findsNothing);

    history.failGetRecent = false;
    await tester.tap(find.widgetWithText(FilledButton, 'Retry'));
    await tester.pumpAndSettle();

    expect(find.text('Could not load your history.'), findsNothing);
    expect(find.byKey(const Key('history-row-0')), findsOneWidget);
    expect(find.text('Track a'), findsOneWidget);
    expect(history.getRecentCalls, 2);
  });

  testWidgets('resume triggers refresh', (tester) async {
    history.entries = [
      HistoryEntry(track: track('a'), playedAt: '2026-12-18T10:30:00'),
    ];
    await pumpHistory(tester);
    expect(history.getRecentCalls, 1);

    history.getRecentCalls = 0;
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pumpAndSettle();

    expect(history.getRecentCalls, 1);
  });

  testWidgets('refresh keeps existing rows visible while loading', (
    tester,
  ) async {
    history.entries = [
      HistoryEntry(track: track('a'), playedAt: '2026-12-18T10:30:00'),
    ];
    final container = await pumpHistory(tester);
    expect(find.text('Track a'), findsOneWidget);

    final gate = Completer<void>();
    history.blockNextGetRecent = gate;
    final refresh = container.read(historyControllerProvider.notifier).refresh();
    await tester.pump();

    expect(find.text('Track a'), findsOneWidget);
    expect(find.byType(CircularProgressIndicator), findsNothing);

    gate.complete();
    await refresh;
    await tester.pumpAndSettle();
    expect(history.getRecentCalls, 2);
  });
}
