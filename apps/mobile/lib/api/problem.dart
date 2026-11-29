/// A failed wallet call: an RFC 9457 problem from the service, or no response
/// at all ([ApiProblem.offline]). `slug` is the last path segment of the
/// problem `type` (`https://vintem.dev/problems/<slug>`).
class ApiProblem implements Exception {
  const ApiProblem({required this.status, required this.slug, this.detail, this.retryAfter});

  /// The service could not be reached (connection refused, DNS, timeout).
  static const offline = ApiProblem(status: 0, slug: 'offline');

  final int status;
  final String slug;
  final String? detail;
  final Duration? retryAfter;

  bool get isOffline => status == 0;
  bool get isUnauthenticated => status == 401;

  /// Default message for problems a screen has no specific wording for.
  String get message => switch (slug) {
        'offline' => 'Can\'t reach the wallet service. Check your connection and try again.',
        'ledger-unavailable' => 'The ledger is not responding. Try again in a moment.',
        'unauthenticated' => sessionEndedMessage,
        'unknown' => 'Something went wrong (HTTP $status). Try again.',
        _ => detail ?? 'Something went wrong (HTTP $status). Try again.',
      };

  static const sessionEndedMessage = 'Your session ended. Sign in again.';

  @override
  String toString() => 'ApiProblem($status, $slug, $detail)';
}
