/// Base exception carrying a user-presentable message.
class AppException implements Exception {
  const AppException(this.message);

  final String message;

  @override
  String toString() => 'AppException: $message';
}

/// Raised when user input fails validation.
class ValidationException extends AppException {
  const ValidationException(super.message);
}
