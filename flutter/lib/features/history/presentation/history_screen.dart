import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../../core/errors/friendly_error.dart';
import '../../../core/utils/formatters.dart';
import '../../../core/widgets/cover_art.dart';
import '../../player/presentation/player_providers.dart';
import '../domain/history_entry.dart';
import 'history_providers.dart';

class HistoryScreen extends ConsumerStatefulWidget {
  const HistoryScreen({super.key});

  @override
  ConsumerState<HistoryScreen> createState() => _HistoryScreenState();
}

class _HistoryScreenState extends ConsumerState<HistoryScreen>
    with WidgetsBindingObserver {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      ref.read(historyControllerProvider.notifier).refresh();
    }
  }

  Future<void> _refresh() async {
    await ref.read(historyControllerProvider.notifier).refresh();
  }

  Widget _buildBody(
    AsyncValue<List<HistoryEntry>> history,
    List<HistoryEntry>? entries,
  ) {
    if (entries != null) {
      if (entries.isEmpty) {
        return const Center(
          child: Text('No plays yet. Play a song from your library.'),
        );
      }
      return ListView.builder(
        itemCount: entries.length,
        itemBuilder: (context, index) {
          final entry = entries[index];
          final track = entry.track;
          return ListTile(
            key: Key('history-row-$index'),
            leading: CoverArt(url: track.thumbnailUrl, size: 48),
            title: Text(
              track.title,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
            subtitle: Text(
              track.artist,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
            trailing: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.end,
              children: [
                Text(track.durationLabel),
                Text(
                  formatPlayedAt(entry.playedAt),
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ],
            ),
            onTap: () => playWithFeedback(
              ref,
              context,
              entry.track,
              queue: entries.map((e) => e.track).toList(),
              index: index,
            ),
          );
        },
      );
    }
    if (history.isLoading) {
      return const Center(child: CircularProgressIndicator());
    }
    final error = history.error;
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 24),
            child: Text(
              error == null
                  ? 'Could not load your history.'
                  : friendlyErrorMessage(
                      error,
                      fallback: 'Could not load your history.',
                    ),
              textAlign: TextAlign.center,
            ),
          ),
          const SizedBox(height: 12),
          FilledButton(onPressed: _refresh, child: const Text('Retry')),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final history = ref.watch(historyControllerProvider);
    return Scaffold(
      appBar: AppBar(title: const Text('History')),
      body: _buildBody(history, history.value),
    );
  }
}
