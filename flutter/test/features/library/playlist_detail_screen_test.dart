import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/core/theme/app_theme_data.dart';
import 'package:sonara/features/history/presentation/history_providers.dart';
import 'package:sonara/features/library/domain/playlist.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/library/presentation/playlist_detail_screen.dart';
import 'package:sonara/features/player/presentation/player_providers.dart';

import '../player/support/player_fakes.dart';

Track track(String id) {
  return Track(
    videoId: id,
    title: 'Track $id',
    artist: 'Artist $id',
    durationMs: 60000,
  );
}

void expectFeedbackVisibleInSheet(WidgetTester tester, String message) {
  final sheet = find.byType(BottomSheet);
  expect(sheet, findsOneWidget);
  final feedback = find.descendant(
    of: sheet,
    matching: find.text(message),
  );
  expect(feedback, findsOneWidget, reason: 'feedback must be inside BottomSheet');
  expect(feedback.hitTestable(), findsOneWidget);

  final sheetRect = tester.getRect(sheet);
  final feedbackRect = tester.getRect(feedback);
  final screenSize = tester.view.physicalSize / tester.view.devicePixelRatio;
  expect(sheetRect.contains(feedbackRect.center), isTrue);
  expect(feedbackRect.top, greaterThanOrEqualTo(0));
  expect(feedbackRect.bottom, lessThanOrEqualTo(screenSize.height));
  expect(feedbackRect.bottom, lessThanOrEqualTo(sheetRect.bottom));
}

void main() {
  late FakePlaybackEngine engine;
  late FakeTrackRepository trackRepo;
  late FakePlaylistRepository playlistRepo;
  late FakeHistoryRepository history;

  setUp(() {
    engine = FakePlaybackEngine();
    trackRepo = FakeTrackRepository();
    playlistRepo = FakePlaylistRepository()
      ..playlists = [
        const Playlist(
          playlistId: 'p1',
          title: 'Mix',
          description: 'Chill songs',
        ),
      ];
    history = FakeHistoryRepository();
  });

  tearDown(() async {
    await engine.dispose();
  });

  Future<ProviderContainer> pumpDetail(WidgetTester tester) async {
    tester.view.physicalSize = const Size(390 * 3, 844 * 3);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.reset);
    final router = GoRouter(
      initialLocation: '/library',
      routes: [
        GoRoute(
          path: '/library',
          builder: (_, _) =>
              const Scaffold(body: Center(child: Text('library-home'))),
          routes: [
            GoRoute(
              path: 'playlists/:id',
              builder: (_, state) =>
                  PlaylistDetailScreen(playlistId: state.pathParameters['id']!),
            ),
          ],
        ),
      ],
    );
    addTearDown(router.dispose);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          playbackEngineProvider.overrideWithValue(engine),
          trackRepositoryProvider.overrideWithValue(trackRepo),
          playlistRepositoryProvider.overrideWithValue(playlistRepo),
          historyRepositoryProvider.overrideWithValue(history),
        ],
        child: MaterialApp.router(
          theme: buildThemeData(AppTheme.youtubeMusic),
          routerConfig: router,
        ),
      ),
    );
    await tester.pumpAndSettle();
    router.push('/library/playlists/p1');
    await tester.pumpAndSettle();
    return ProviderScope.containerOf(
      tester.element(find.byType(PlaylistDetailScreen)),
      listen: false,
    );
  }

  testWidgets('renders header, description, track count, and rows', (
    tester,
  ) async {
    playlistRepo.playlistTracks = [track('a'), track('b')];
    await pumpDetail(tester);

    expect(find.text('Mix'), findsNWidgets(2));
    expect(find.text('Chill songs'), findsOneWidget);
    expect(find.text('2 tracks'), findsOneWidget);
    expect(find.text('Track a'), findsOneWidget);
    expect(find.text('Track b'), findsOneWidget);
    expect(find.byTooltip('Reorder Track a'), findsOneWidget);
    expect(find.byTooltip('Remove Track a'), findsOneWidget);
    expect(find.byTooltip('Delete playlist'), findsOneWidget);
    expect(find.byType(ReorderableListView), findsOneWidget);
    expect(
      find.text('This playlist is empty. Tap Add songs to add from your library.'),
      findsNothing,
    );
  });

  testWidgets('empty state disables Play all and Shuffle but not Add songs', (
    tester,
  ) async {
    await pumpDetail(tester);

    expect(find.text('Mix'), findsNWidgets(2));
    expect(find.text('Chill songs'), findsOneWidget);
    expect(find.text('0 tracks'), findsOneWidget);
    expect(
      find.text('This playlist is empty. Tap Add songs to add from your library.'),
      findsOneWidget,
    );
    final playAll = tester.widget<FilledButton>(
      find.widgetWithText(FilledButton, 'Play all'),
    );
    expect(playAll.onPressed, isNull);
    final shuffle = tester.widget<OutlinedButton>(
      find.widgetWithText(OutlinedButton, 'Shuffle'),
    );
    expect(shuffle.onPressed, isNull);
    final addSongs = tester.widget<OutlinedButton>(
      find.widgetWithText(OutlinedButton, 'Add songs'),
    );
    expect(addSongs.onPressed, isNotNull);
  });

  testWidgets('tap track plays with playlist as queue', (tester) async {
    playlistRepo.playlistTracks = [track('a'), track('b'), track('c')];
    final container = await pumpDetail(tester);

    await tester.tap(find.text('Track b'));
    await tester.pumpAndSettle();

    final state = container.read(playerControllerProvider);
    expect(state.track!.videoId, 'b');
    expect(state.queue.map((t) => t.videoId), ['a', 'b', 'c']);
    expect(state.currentIndex, 1);
    expect(engine.playCalls, 1);
  });

  testWidgets('Play all plays in order and Shuffle enables shuffle with playlist queue', (
    tester,
  ) async {
    playlistRepo.playlistTracks = [track('a'), track('b'), track('c')];
    final container = await pumpDetail(tester);

    await tester.tap(find.text('Play all'));
    await tester.pumpAndSettle();
    var state = container.read(playerControllerProvider);
    expect(state.track!.videoId, 'a');
    expect(state.queue.map((t) => t.videoId), ['a', 'b', 'c']);
    expect(state.currentIndex, 0);
    expect(engine.playCalls, 1);

    await tester.tap(find.text('Shuffle'));
    await tester.pumpAndSettle();
    state = container.read(playerControllerProvider);
    expect(state.shuffle, isTrue);
    expect(state.track!.videoId, isIn(['a', 'b', 'c']));
    expect(state.queue.map((t) => t.videoId).toSet(), {'a', 'b', 'c'});
    expect(engine.playCalls, greaterThanOrEqualTo(2));
  });

  testWidgets('reorder success updates order; failure reverts list and shows snackbar', (
    tester,
  ) async {
    playlistRepo.playlistTracks = [track('a'), track('b'), track('c')];
    final container = await pumpDetail(tester);

    // Flutter's ReorderableListView reports newIndex=2 for moving row 0 to
    // index 1 (drop after row 1); screen adjusts to final index 1.
    final list = tester.widget<ReorderableListView>(
      find.byType(ReorderableListView),
    );
    // ignore: deprecated_member_use
    list.onReorder!(0, 2);
    await tester.pumpAndSettle();

    expect(playlistRepo.reorderCalls.single.$1, 'p1');
    expect(playlistRepo.reorderCalls.single.$2, ['b', 'a', 'c']);
    expect(
      container
          .read(playlistDetailControllerProvider('p1'))
          .tracks
          .map((t) => t.videoId),
      ['b', 'a', 'c'],
    );
    expect(
      tester.getTopLeft(find.text('Track b')).dy,
      lessThan(tester.getTopLeft(find.text('Track a')).dy),
    );
    expect(
      tester.getTopLeft(find.text('Track a')).dy,
      lessThan(tester.getTopLeft(find.text('Track c')).dy),
    );

    playlistRepo.failReorder = true;
    final listAfter = tester.widget<ReorderableListView>(
      find.byType(ReorderableListView),
    );
    // ignore: deprecated_member_use
    listAfter.onReorder!(0, 2);
    await tester.pumpAndSettle();

    expect(find.text('Could not reorder this playlist.'), findsOneWidget);
    expect(
      container
          .read(playlistDetailControllerProvider('p1'))
          .tracks
          .map((t) => t.videoId),
      ['b', 'a', 'c'],
    );
    expect(find.text('Track a'), findsOneWidget);
    expect(find.text('Track b'), findsOneWidget);
    expect(find.text('Track c'), findsOneWidget);
  });

  testWidgets(
    'Add songs sheet lists only songs not in playlist; Add calls repo and removes row',
    (tester) async {
      playlistRepo.playlistTracks = [track('a'), track('b')];
      trackRepo.tracks = [track('a'), track('b'), track('c'), track('d')];
      playlistRepo.catalog = {'c': track('c'), 'd': track('d')};
      final container = await pumpDetail(tester);

      await tester.tap(find.text('Add songs'));
      await tester.pumpAndSettle();

      expect(find.byKey(const Key('add-song-c')), findsOneWidget);
      expect(find.byKey(const Key('add-song-d')), findsOneWidget);
      expect(find.byKey(const Key('add-song-a')), findsNothing);
      expect(find.byKey(const Key('add-song-b')), findsNothing);

      await tester.tap(find.byKey(const Key('add-song-c')));
      await tester.pumpAndSettle();

      expect(playlistRepo.addTrackCalls.single, ('p1', 'c'));
      expect(playlistRepo.getPlaylistTracksCalls, 2);
      expectFeedbackVisibleInSheet(tester, 'Added to playlist');
      expect(find.byType(BottomSheet), findsOneWidget);
      expect(find.byKey(const Key('add-song-c')), findsNothing);
      expect(find.byKey(const Key('add-song-d')), findsOneWidget);
      expect(
        container
            .read(playlistDetailControllerProvider('p1'))
            .tracks
            .map((t) => t.videoId),
        ['a', 'b', 'c'],
      );
    },
  );

  testWidgets('Add songs sheet shows empty state when nothing left to add', (
    tester,
  ) async {
    playlistRepo.playlistTracks = [track('a')];
    trackRepo.tracks = [track('a')];
    await pumpDetail(tester);

    await tester.tap(find.text('Add songs'));
    await tester.pumpAndSettle();

    expect(
      find.text('All songs in your library are already in this playlist.'),
      findsOneWidget,
    );
  });

  testWidgets('Add songs sheet error shows Retry and reloads', (tester) async {
    playlistRepo.playlistTracks = [track('a')];
    trackRepo
      ..tracks = [track('a'), track('c')]
      ..failGetTracks = true;
    playlistRepo.catalog = {'c': track('c')};
    await pumpDetail(tester);

    await tester.tap(find.text('Add songs'));
    await tester.pumpAndSettle();

    expect(find.text('Could not load your library.'), findsOneWidget);
    expect(find.text('Retry'), findsOneWidget);

    trackRepo.failGetTracks = false;
    await tester.tap(find.text('Retry'));
    await tester.pumpAndSettle();

    expect(find.byKey(const Key('add-song-c')), findsOneWidget);
  });

  testWidgets('Add songs add failure keeps row and shows inline error feedback', (
    tester,
  ) async {
    playlistRepo.playlistTracks = [track('a')];
    trackRepo.tracks = [track('a'), track('c')];
    playlistRepo
      ..catalog = {'c': track('c')}
      ..failAddTrack = true;
    await pumpDetail(tester);

    await tester.tap(find.text('Add songs'));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('add-song-c')));
    await tester.pumpAndSettle();

    expect(playlistRepo.addTrackCalls.single, ('p1', 'c'));
    expectFeedbackVisibleInSheet(
      tester,
      'Could not add the track to this playlist.',
    );
    expect(find.byType(BottomSheet), findsOneWidget);
    expect(find.byKey(const Key('add-song-c')), findsOneWidget);
  });

  testWidgets('remove row button removes track and delete playlist confirms then pops', (
    tester,
  ) async {
    playlistRepo.playlistTracks = [track('a'), track('b'), track('c')];
    await pumpDetail(tester);

    await tester.tap(find.byTooltip('Remove Track b'));
    await tester.pumpAndSettle();

    expect(playlistRepo.removeTrackCalls.single, ('p1', 'b'));
    expect(find.text('Track b'), findsNothing);
    expect(find.text('2 tracks'), findsOneWidget);

    await tester.tap(find.byTooltip('Delete playlist'));
    await tester.pumpAndSettle();
    expect(find.text('Delete playlist?'), findsOneWidget);
    expect(
      find.text('"Mix" and its track list will be removed.'),
      findsOneWidget,
    );
    await tester.tap(find.byKey(const Key('confirm-dialog-cancel')));
    await tester.pumpAndSettle();
    expect(playlistRepo.deleteCalls, isEmpty);
    expect(find.byType(PlaylistDetailScreen), findsOneWidget);

    await tester.tap(find.byTooltip('Delete playlist'));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('confirm-dialog-confirm')));
    await tester.pumpAndSettle();

    expect(playlistRepo.deleteCalls.single, 'p1');
    expect(find.byType(PlaylistDetailScreen), findsNothing);
    expect(find.text('library-home'), findsOneWidget);
  });

  testWidgets('remove failure keeps row and shows error snackbar', (
    tester,
  ) async {
    playlistRepo
      ..playlistTracks = [track('a'), track('b')]
      ..failRemoveTrack = true;
    await pumpDetail(tester);

    await tester.tap(find.byTooltip('Remove Track b'));
    await tester.pumpAndSettle();

    expect(find.text('Track b'), findsOneWidget);
    expect(
      find.text('Could not remove the track from this playlist.'),
      findsOneWidget,
    );
  });

  testWidgets('delete failure keeps screen and shows error snackbar', (
    tester,
  ) async {
    playlistRepo
      ..playlistTracks = [track('a')]
      ..failDelete = true;
    await pumpDetail(tester);

    await tester.tap(find.byTooltip('Delete playlist'));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const Key('confirm-dialog-confirm')));
    await tester.pumpAndSettle();

    expect(find.byType(PlaylistDetailScreen), findsOneWidget);
    expect(find.text('Could not delete this playlist.'), findsOneWidget);
  });

  testWidgets('load failure shows error and Retry reloads', (tester) async {
    playlistRepo
      ..playlistTracks = [track('a')]
      ..failGetPlaylistTracks = true;
    await pumpDetail(tester);

    expect(find.text('Could not load this playlist.'), findsOneWidget);
    expect(find.text('Retry'), findsOneWidget);

    playlistRepo.failGetPlaylistTracks = false;
    await tester.tap(find.text('Retry'));
    await tester.pumpAndSettle();

    expect(find.text('Track a'), findsOneWidget);
    expect(find.text('Could not load this playlist.'), findsNothing);
  });

  testWidgets('edit button opens prefilled dialog', (tester) async {
    await pumpDetail(tester);
    await tester.tap(find.byKey(const Key('edit-playlist-button')));
    await tester.pumpAndSettle();

    expect(find.text('Edit playlist'), findsOneWidget);
    final titleField = tester.widget<TextField>(
      find.byKey(const Key('edit-playlist-title-field')),
    );
    final descField = tester.widget<TextField>(
      find.byKey(const Key('edit-playlist-description-field')),
    );
    expect(titleField.controller!.text, 'Mix');
    expect(descField.controller!.text, 'Chill songs');
  });

  testWidgets('saving edit updates repo, closes dialog, and refreshes header', (tester) async {
    await pumpDetail(tester);
    await tester.tap(find.byKey(const Key('edit-playlist-button')));
    await tester.pumpAndSettle();

    await tester.enterText(find.byKey(const Key('edit-playlist-title-field')), '  Road Trip  ');
    await tester.enterText(find.byKey(const Key('edit-playlist-description-field')), '  Driving songs  ');
    await tester.tap(find.byKey(const Key('edit-playlist-save')));
    await tester.pumpAndSettle();

    expect(playlistRepo.updateCalls.single, ('p1', 'Road Trip', 'Driving songs'));
    expect(find.text('Edit playlist'), findsNothing);
    expect(find.text('Road Trip'), findsNWidgets(2));
    expect(find.text('Driving songs'), findsOneWidget);
    expect(find.text('Mix'), findsNothing);
  });

  testWidgets('blank title shows inline error and does not save', (tester) async {
    await pumpDetail(tester);
    await tester.tap(find.byKey(const Key('edit-playlist-button')));
    await tester.pumpAndSettle();

    await tester.enterText(find.byKey(const Key('edit-playlist-title-field')), '   ');
    await tester.tap(find.byKey(const Key('edit-playlist-save')));
    await tester.pumpAndSettle();

    expect(find.text('Title is required.'), findsOneWidget);
    expect(playlistRepo.updateCalls, isEmpty);
    expect(find.text('Edit playlist'), findsOneWidget);
  });

  testWidgets('clearing description removes it from header and sends null', (tester) async {
    await pumpDetail(tester);
    await tester.tap(find.byKey(const Key('edit-playlist-button')));
    await tester.pumpAndSettle();

    await tester.enterText(find.byKey(const Key('edit-playlist-description-field')), '   ');
    await tester.tap(find.byKey(const Key('edit-playlist-save')));
    await tester.pumpAndSettle();

    expect(playlistRepo.updateCalls.single, ('p1', 'Mix', null));
    expect(find.text('Chill songs'), findsNothing);
  });

  testWidgets('save failure keeps dialog open with error message', (tester) async {
    playlistRepo.failUpdate = true;
    await pumpDetail(tester);
    await tester.tap(find.byKey(const Key('edit-playlist-button')));
    await tester.pumpAndSettle();

    await tester.enterText(find.byKey(const Key('edit-playlist-title-field')), 'Road Trip');
    await tester.tap(find.byKey(const Key('edit-playlist-save')));
    await tester.pumpAndSettle();

    expect(find.text('Could not update this playlist.'), findsOneWidget);
    expect(find.text('Edit playlist'), findsOneWidget);
    final titleField = tester.widget<TextField>(
      find.byKey(const Key('edit-playlist-title-field')),
    );
    expect(titleField.controller!.text, 'Road Trip');
    expect(find.text('Mix'), findsNWidgets(2));
  });

  testWidgets('save button is disabled while update is in flight', (tester) async {
    final gate = Completer<void>();
    playlistRepo.updateCompleter = gate;
    await pumpDetail(tester);
    await tester.tap(find.byKey(const Key('edit-playlist-button')));
    await tester.pumpAndSettle();

    await tester.enterText(find.byKey(const Key('edit-playlist-title-field')), 'Road Trip');
    await tester.tap(find.byKey(const Key('edit-playlist-save')));
    await tester.pump();

    final saveButton = tester.widget<FilledButton>(
      find.byKey(const Key('edit-playlist-save')),
    );
    expect(saveButton.onPressed, isNull);
    expect(playlistRepo.updateCalls, hasLength(1));

    gate.complete();
    await tester.pumpAndSettle();
    expect(playlistRepo.updateCalls, hasLength(1));
    expect(find.text('Edit playlist'), findsNothing);
  });

  testWidgets('edit button is hidden when playlist metadata failed to load', (tester) async {
    playlistRepo.failGetPlaylists = true;
    await pumpDetail(tester);

    expect(find.text('Could not load this playlist.'), findsOneWidget);
    expect(find.byKey(const Key('edit-playlist-button')), findsNothing);
  });
}
