import 'dart:async';
import 'dart:js_interop';
import 'dart:typed_data';

import '../../../core/utils/formatters.dart';

@JS('Blob')
extension type _JSBlob._(JSObject _) implements JSObject {
  external factory _JSBlob(JSArray<JSAny> parts, _BlobPropertyBag options);
}

extension type _BlobPropertyBag._(JSObject _) implements JSObject {
  external factory _BlobPropertyBag({String type});
}

@JS('URL')
extension type _JSURL._(JSObject _) implements JSObject {
  external static String createObjectURL(_JSBlob blob);
  external static void revokeObjectURL(String url);
}

@JS('document')
external _JSDocument get _document;

extension type _JSDocument._(JSObject _) implements JSObject {
  external _JSAudioElement createElement(String tagName);
}

extension type _JSAudioElement._(JSObject _) implements JSObject {
  external set preload(String value);
  external set src(String value);
  external double get duration;
  external void load();
  external void addEventListener(String type, JSFunction listener);
  external void removeAttribute(String name);
}

Future<int> readAudioDurationMs({
  required String? path,
  required Uint8List bytes,
}) async {
  String? objectUrl;
  _JSAudioElement? audio;
  final completer = Completer<int>();

  try {
    final blob = _JSBlob(
      <JSAny>[bytes.toJS].toJS,
      _BlobPropertyBag(type: 'audio/mpeg'),
    );
    objectUrl = _JSURL.createObjectURL(blob);
    audio = _document.createElement('audio')
      ..preload = 'metadata'
      ..src = objectUrl;

    audio.addEventListener(
      'loadedmetadata',
      ((JSAny _) {
        if (completer.isCompleted) return;
        final seconds = audio!.duration;
        if (seconds.isFinite && seconds > 0) {
          completer.complete(clampDurationMs((seconds * 1000).round()));
        } else {
          completer.complete(0);
        }
      }).toJS,
    );

    audio.addEventListener(
      'error',
      ((JSAny _) {
        if (!completer.isCompleted) completer.complete(0);
      }).toJS,
    );

    audio.load();
    return await completer.future.timeout(
      const Duration(seconds: 3),
      onTimeout: () => 0,
    );
  } catch (_) {
    return 0;
  } finally {
    if (audio != null) {
      try {
        audio.removeAttribute('src');
        audio.load();
      } catch (_) {}
    }
    if (objectUrl != null) {
      try {
        _JSURL.revokeObjectURL(objectUrl);
      } catch (_) {}
    }
  }
}
