import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import 'player_providers.dart';

class QueueSheet extends ConsumerWidget {
  const QueueSheet({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(playerControllerProvider);
    final controller = ref.read(playerControllerProvider.notifier);
    final colorScheme = Theme.of(context).colorScheme;
    final queue = state.queue;
    final currentIndex = state.currentIndex;

    return SafeArea(
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxHeight: MediaQuery.sizeOf(context).height * 0.72,
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(20, 8, 20, 8),
              child: Align(
                alignment: Alignment.centerLeft,
                child: Text(
                  'Queue',
                  style: Theme.of(context).textTheme.titleLarge,
                ),
              ),
            ),
            if (queue.isEmpty)
              Padding(
                padding: const EdgeInsets.fromLTRB(20, 16, 20, 28),
                child: Text(
                  'Your queue is empty.',
                  style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                    color: colorScheme.onSurfaceVariant,
                  ),
                ),
              )
            else
              Flexible(
                child: ListView.builder(
                  shrinkWrap: true,
                  itemCount: queue.length,
                  itemBuilder: (context, index) {
                    final track = queue[index];
                    final isActive = index == currentIndex;
                    final tile = ListTile(
                      key: Key('queue-item-$index'),
                      tileColor: isActive ? colorScheme.primaryContainer : null,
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
                      trailing: Text(track.durationLabel),
                      onTap: () {
                        controller.playAt(index);
                        Navigator.of(context).pop();
                      },
                    );
                    if (!isActive) return tile;
                    return Container(
                      key: ValueKey('queue-active-$index'),
                      child: tile,
                    );
                  },
                ),
              ),
          ],
        ),
      ),
    );
  }
}
