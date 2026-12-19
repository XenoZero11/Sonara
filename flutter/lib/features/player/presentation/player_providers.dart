import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../library/domain/track.dart';
import '../data/just_audio_engine.dart';
import '../domain/playback_engine.dart';
import '../domain/playback_models.dart';
import '../domain/player_controller.dart';

final playbackEngineProvider = Provider<PlaybackEngine>((ref) {
  final engine = JustAudioEngine();
  ref.onDispose(engine.dispose);
  return engine;
});

final playerControllerProvider =
    NotifierProvider<PlayerController, PlaybackSnapshot>(PlayerController.new);

Future<void> playWithFeedback(
  WidgetRef ref,
  BuildContext context,
  Track track, {
  List<Track> queue = const [],
  int index = 0,
}) async {
  final controller = ref.read(playerControllerProvider.notifier);
  await controller.playTrack(track, queue: queue, index: index);
  if (!context.mounted) return;
  final error = ref.read(playerControllerProvider).error;
  if (error == null) return;
  ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(
      SnackBar(
        content: Text(error),
        action: SnackBarAction(
          label: 'Dismiss',
          onPressed: controller.clearError,
        ),
      ),
    );
}
