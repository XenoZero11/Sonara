import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/features/player/data/just_audio_engine.dart';

void main() {
  test('configureAudioSession swallows audio session failures', () async {
    await configureAudioSession(
      Future.error(Exception('audio session unavailable')),
    );
  });
}
