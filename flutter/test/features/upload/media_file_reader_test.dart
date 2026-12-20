import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/features/upload/data/file_picker_media_reader.dart';
import 'package:sonara/features/upload/domain/media_file_reader.dart';

Matcher throwsValidation(String message) {
  return throwsA(
    isA<ValidationException>().having((e) => e.message, 'message', message),
  );
}

void main() {
  group('validateAudioSize', () {
    test('rejects empty files', () {
      expect(
        () => validateAudioSize(0),
        throwsValidation('Audio file is empty'),
      );
    });

    test('accepts exact limit', () {
      expect(() => validateAudioSize(kMaxAudioBytes), returnsNormally);
    });

    test('rejects one byte over limit', () {
      expect(
        () => validateAudioSize(kMaxAudioBytes + 1),
        throwsValidation('Audio file exceeds the 50 MB limit'),
      );
    });
  });

  group('validateCoverSize', () {
    test('rejects empty files', () {
      expect(
        () => validateCoverSize(0),
        throwsValidation('Cover image is empty'),
      );
    });

    test('accepts exact limit', () {
      expect(() => validateCoverSize(kMaxCoverBytes), returnsNormally);
    });

    test('rejects one byte over limit', () {
      expect(
        () => validateCoverSize(kMaxCoverBytes + 1),
        throwsValidation('Cover image exceeds the 5 MB limit'),
      );
    });
  });
}
