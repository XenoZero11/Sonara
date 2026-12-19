import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/features/history/domain/history_entry.dart';
import 'package:sonara/features/history/presentation/history_providers.dart';
import 'package:sonara/features/library/domain/track.dart';

import '../player/support/player_fakes.dart';

Track track(String id) {
  return Track(
    videoId: id,
    title: 'Track $id',
    artist: 'Artist $id',
    durationMs: 100000,
  );
}

void main() {
  late FakeHistoryRepository fake;
  late ProviderContainer container;

  setUp(() {
    fake = FakeHistoryRepository();
    container = ProviderContainer(
      overrides: [historyRepositoryProvider.overrideWithValue(fake)],
    );
  });

  tearDown(() {
    container.dispose();
  });

  test('build loads recent history entries', () async {
    fake.entries = [
      HistoryEntry(track: track('a'), playedAt: '2026-12-18T10:30:45'),
    ];

    final entries = await container.read(historyControllerProvider.future);

    expect(entries.single.track.videoId, 'a');
    expect(entries.single.playedAt, '2026-12-18T10:30:45');
    expect(fake.getRecentCalls, 1);
  });

  test('build failure surfaces AppException with history fallback', () async {
    fake.failGetRecent = true;

    await expectLater(
      container.read(historyControllerProvider.future),
      throwsA(
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Could not load your history.',
        ),
      ),
    );
  });

  test('refresh reloads entries and replaces previous list', () async {
    fake.entries = [
      HistoryEntry(track: track('a'), playedAt: '2026-12-18T10:30:45'),
    ];
    await container.read(historyControllerProvider.future);

    fake.entries = [
      HistoryEntry(track: track('b'), playedAt: '2026-12-18T11:00:00'),
      HistoryEntry(track: track('a'), playedAt: '2026-12-18T10:30:45'),
    ];
    await container.read(historyControllerProvider.notifier).refresh();

    final entries = container.read(historyControllerProvider).value!;
    expect(entries.map((e) => e.track.videoId), ['b', 'a']);
    expect(fake.getRecentCalls, 2);
  });

  test('refresh keeps previous entries visible while loading', () async {
    fake.entries = [
      HistoryEntry(track: track('a'), playedAt: '2026-12-18T10:30:45'),
    ];
    await container.read(historyControllerProvider.future);

    final gate = Completer<void>();
    fake.blockNextGetRecent = gate;
    final refresh = container.read(historyControllerProvider.notifier).refresh();

    final loading = container.read(historyControllerProvider);
    expect(loading.value!.map((e) => e.track.videoId), ['a']);

    gate.complete();
    await refresh;
    expect(
      container.read(historyControllerProvider).value!.map((e) => e.track.videoId),
      ['a'],
    );
  });

  test('refresh failure surfaces AppException with history fallback', () async {
    fake.entries = [
      HistoryEntry(track: track('a'), playedAt: '2026-12-18T10:30:45'),
    ];
    await container.read(historyControllerProvider.future);
    fake.failGetRecent = true;

    await container.read(historyControllerProvider.notifier).refresh();

    final failed = container.read(historyControllerProvider);
    expect(
      failed.error,
      isA<AppException>().having(
        (e) => e.message,
        'message',
        'Could not load your history.',
      ),
    );
  });
}
