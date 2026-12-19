import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/core/theme/app_theme_data.dart';
import 'package:sonara/features/history/presentation/history_providers.dart';
import 'package:sonara/features/library/domain/playlist.dart';
import 'package:sonara/features/library/domain/track.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/player/presentation/player_providers.dart';
import 'package:sonara/features/search/presentation/search_providers.dart';
import 'package:sonara/features/search/presentation/search_screen.dart';

import '../player/support/player_fakes.dart';

Track track(String id) {
  return Track(
    videoId: id,
    title: 'Track $id',
    artist: 'Artist $id',
    durationMs: 60000,
  );
}

const searchHint = 'Search songs, artists or albums in your library.';

void main() {
  late FakePlaybackEngine engine;
  late FakeTrackRepository trackRepo;
  late FakePlaylistRepository playlistRepo;
  late FakeHistoryRepository history;

  setUp(() {
    engine = FakePlaybackEngine();
    trackRepo = FakeTrackRepository();
    playlistRepo = FakePlaylistRepository();
    history = FakeHistoryRepository();
  });

  tearDown(() async {
    await engine.dispose();
  });

  Future<ProviderContainer> pumpSearch(WidgetTester tester) async {
    tester.view.physicalSize = const Size(390 * 3, 844 * 3);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          playbackEngineProvider.overrideWithValue(engine),
          trackRepositoryProvider.overrideWithValue(trackRepo),
          playlistRepositoryProvider.overrideWithValue(playlistRepo),
          historyRepositoryProvider.overrideWithValue(history),
        ],
        child: MaterialApp(
          theme: buildThemeData(AppTheme.youtubeMusic),
          home: const SearchScreen(),
        ),
      ),
    );
    await tester.pumpAndSettle();
    return ProviderScope.containerOf(
      tester.element(find.byType(SearchScreen)),
      listen: false,
    );
  }

  Future<void> typeQuery(WidgetTester tester, String query) async {
    await tester.enterText(find.byKey(const Key('search-field')), query);
    await tester.pump(const Duration(milliseconds: 300));
    await tester.pumpAndSettle();
  }

  Future<void> openActions(WidgetTester tester, int index) async {
    await tester.longPress(find.byKey(Key('search-result-$index')));
    await tester.pumpAndSettle();
  }

  testWidgets(
    'shows hint when empty, spinner while searching, results after debounce',
    (tester) async {
      await pumpSearch(tester);
      expect(find.text(searchHint), findsOneWidget);
      expect(find.byKey(const Key('search-clear')), findsNothing);

      final completer = Completer<List<Track>>();
      trackRepo.searchCompleters['son'] = completer;
      await tester.enterText(find.byKey(const Key('search-field')), 'son');
      await tester.pump(const Duration(milliseconds: 300));
      await tester.pump();

      expect(trackRepo.searchCalls, ['son']);
      expect(find.byType(CircularProgressIndicator), findsOneWidget);
      expect(find.text(searchHint), findsNothing);

      completer.complete([track('a'), track('b')]);
      await tester.pumpAndSettle();

      expect(find.byType(CircularProgressIndicator), findsNothing);
      expect(find.byKey(const Key('search-result-0')), findsOneWidget);
      expect(find.byKey(const Key('search-result-1')), findsOneWidget);
      expect(find.text('Track a'), findsOneWidget);
      expect(find.text('Artist a'), findsOneWidget);
      expect(find.text('Track b'), findsOneWidget);
    },
  );

  testWidgets(
    'typing triggers debounce 300ms; submit searches immediately; clear button resets',
    (tester) async {
      trackRepo.searchResults = [track('a')];
      final container = await pumpSearch(tester);

      await tester.enterText(find.byKey(const Key('search-field')), 'son');
      await tester.pump();
      expect(find.byKey(const Key('search-clear')), findsOneWidget);
      expect(trackRepo.searchCalls, isEmpty);

      await tester.pump(const Duration(milliseconds: 299));
      expect(trackRepo.searchCalls, isEmpty);

      await tester.pump(const Duration(milliseconds: 1));
      await tester.pumpAndSettle();
      expect(trackRepo.searchCalls, ['son']);
      expect(find.byKey(const Key('search-result-0')), findsOneWidget);

      await tester.tap(find.byKey(const Key('search-clear')));
      await tester.pumpAndSettle();
      expect(find.text(searchHint), findsOneWidget);
      expect(find.byKey(const Key('search-result-0')), findsNothing);
      expect(find.byKey(const Key('search-clear')), findsNothing);
      expect(
        tester
            .widget<TextField>(find.byKey(const Key('search-field')))
            .controller!
            .text,
        isEmpty,
      );
      expect(container.read(searchControllerProvider).query, isEmpty);

      await tester.enterText(find.byKey(const Key('search-field')), 'son');
      await tester.pump();
      await tester.testTextInput.receiveAction(TextInputAction.search);
      await tester.pump();
      expect(trackRepo.searchCalls, ['son', 'son']);

      await tester.pump(const Duration(milliseconds: 300));
      await tester.pumpAndSettle();
      expect(trackRepo.searchCalls, ['son', 'son']);
      expect(find.byKey(const Key('search-result-0')), findsOneWidget);
    },
  );

  testWidgets(
    'no results shows No songs in your library match "<query>".',
    (tester) async {
      await pumpSearch(tester);
      await typeQuery(tester, '  zzz  ');

      expect(trackRepo.searchCalls.single, 'zzz');
      expect(
        find.text('No songs in your library match "zzz".'),
        findsOneWidget,
      );
      expect(find.byKey(const Key('search-result-0')), findsNothing);
    },
  );

  testWidgets('tap result plays with results as queue', (tester) async {
    trackRepo.searchResults = [track('a'), track('b'), track('c')];
    final container = await pumpSearch(tester);
    await typeQuery(tester, 'son');

    await tester.tap(find.byKey(const Key('search-result-1')));
    await tester.pumpAndSettle();

    final state = container.read(playerControllerProvider);
    expect(state.track!.videoId, 'b');
    expect(state.queue.map((t) => t.videoId), ['a', 'b', 'c']);
    expect(state.currentIndex, 1);
    expect(engine.playCalls, 1);
  });

  testWidgets(
    'long-press opens actions: Play now plays; Add to playlist lists playlists and shows Added to <title>',
    (tester) async {
      trackRepo.searchResults = [track('a'), track('b')];
      playlistRepo.playlists = [
        const Playlist(playlistId: 'p1', title: 'Mix'),
        const Playlist(playlistId: 'p2', title: 'Chill'),
      ];
      final container = await pumpSearch(tester);
      await typeQuery(tester, 'son');

      await openActions(tester, 0);
      expect(find.text('Play now'), findsOneWidget);
      expect(find.text('Add to playlist'), findsOneWidget);
      expect(find.byKey(const Key('add-to-playlist-p1')), findsOneWidget);
      expect(find.byKey(const Key('add-to-playlist-p2')), findsOneWidget);

      await tester.tap(find.text('Play now'));
      await tester.pumpAndSettle();

      var playerState = container.read(playerControllerProvider);
      expect(playerState.track!.videoId, 'a');
      expect(playerState.queue.map((t) => t.videoId), ['a', 'b']);
      expect(playerState.currentIndex, 0);
      expect(engine.playCalls, 1);
      expect(find.text('Play now'), findsNothing);

      await openActions(tester, 0);
      await tester.tap(find.byKey(const Key('add-to-playlist-p2')));
      await tester.pumpAndSettle();

      expect(playlistRepo.addTrackCalls.single, ('p2', 'a'));
      expect(find.text('Added to Chill'), findsOneWidget);
      expect(find.text('Dismiss'), findsOneWidget);

      await tester.tap(find.text('Dismiss'));
      await tester.pumpAndSettle();
      expect(container.read(searchControllerProvider).message, isNull);
      expect(find.text('Added to Chill'), findsNothing);
      playerState = container.read(playerControllerProvider);
      expect(playerState.queue.map((t) => t.videoId), ['a', 'b']);
    },
  );

  testWidgets(
    'empty playlists shows No playlists yet. Create one in Library first.',
    (tester) async {
      trackRepo.searchResults = [track('a')];
      await pumpSearch(tester);
      await typeQuery(tester, 'son');

      await openActions(tester, 0);

      expect(
        find.text('No playlists yet. Create one in Library first.'),
        findsOneWidget,
      );
      expect(find.text('Play now'), findsOneWidget);
      expect(find.byKey(const Key('search-result-0')), findsOneWidget);
    },
  );

  testWidgets('search failure shows inline error and Retry searches again', (
    tester,
  ) async {
    trackRepo.failSearch = true;
    await pumpSearch(tester);
    await typeQuery(tester, 'son');

    expect(find.text('Could not search your library.'), findsOneWidget);
    expect(find.byKey(const Key('search-result-0')), findsNothing);

    trackRepo
      ..failSearch = false
      ..searchResults = [track('a')];
    await tester.tap(find.text('Retry'));
    await tester.pumpAndSettle();

    expect(find.text('Could not search your library.'), findsNothing);
    expect(find.byKey(const Key('search-result-0')), findsOneWidget);
    expect(trackRepo.searchCalls, ['son', 'son']);
  });

  testWidgets('playlist load failure shows Could not load your playlists.', (
    tester,
  ) async {
    trackRepo.searchResults = [track('a')];
    playlistRepo.failGetPlaylists = true;
    await pumpSearch(tester);
    await typeQuery(tester, 'son');

    await openActions(tester, 0);

    expect(find.text('Could not load your playlists.'), findsOneWidget);
    expect(find.text('Retry'), findsOneWidget);
  });

  testWidgets('add to playlist failure shows fallback message in snackbar', (
    tester,
  ) async {
    trackRepo.searchResults = [track('a')];
    playlistRepo
      ..playlists = [const Playlist(playlistId: 'p1', title: 'Mix')]
      ..failAddTrack = true;
    final container = await pumpSearch(tester);
    await typeQuery(tester, 'son');

    await openActions(tester, 0);
    await tester.tap(find.byKey(const Key('add-to-playlist-p1')));
    await tester.pumpAndSettle();

    expect(
      find.text('Could not add the track to that playlist.'),
      findsOneWidget,
    );
    expect(
      container.read(searchControllerProvider).message,
      'Could not add the track to that playlist.',
    );
  });
}
