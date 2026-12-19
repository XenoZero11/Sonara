import 'package:flutter_riverpod/flutter_riverpod.dart';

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
