import 'package:urdume/urdume.dart';

/// A failed wallet call: an RFC 9457 problem from the service, or no response
/// at all ([ApiProblem.offline]). `slug` is the last path segment of the
/// problem `type` (`https://vintem.dev/problems/<slug>`).
class ApiProblem implements Exception {
  const ApiProblem({required this.status, required this.slug, this.detail, this.retryAfter, this.maxAmountMinor});

  /// The service could not be reached (connection refused, DNS, timeout).
  static const offline = ApiProblem(status: 0, slug: 'offline');

  final int status;
  final String slug;
  final String? detail;
  final Duration? retryAfter;

  /// The per-Pix limit a `limit-exceeded` problem names, in centavos.
  final int? maxAmountMinor;

  bool get isOffline => status == 0;
  bool get isUnauthenticated => status == 401;

  /// The sandbox's per-Pix limit, for a `limit-exceeded` without one.
  static const defaultMaxAmountMinor = 500000;

  /// App wording for a problem. The service's `detail` is written for
  /// developers and is never shown.
  String get message => switch (slug) {
    'offline' => 'Can\'t reach the wallet service. Check your connection and try again.',
    'ledger-unavailable' => 'The ledger is not responding. Try again in a moment.',
    'payments-unavailable' => 'Payments is not responding. Try again in a moment.',
    'charge-expired' => 'This charge has expired. Ask the merchant for a new code.',
    'charge-already-paid' => 'This charge is already paid.',
    'charge-payment-in-progress' => 'Someone is paying this charge right now. Check with the merchant before paying.',
    'charge-not-payable' => 'This charge can no longer be paid.',
    'charge-not-found' => 'No Vintém merchant has a charge with this code.',
    'charge-payment-rejected' => 'This payment was refused and no money moved.',
    'unauthenticated' => sessionEndedMessage,
    'insufficient-balance' => 'Not enough balance.',
    'limit-exceeded' => 'The limit per Pix is ${formatBrl(maxAmountMinor ?? defaultMaxAmountMinor)}.',
    'transfer-rejected' => 'This transfer was refused and no money moved.',
    'self-transfer' => 'This key is yours. Choose another account.',
    'idempotency-conflict' => 'This Pix was already sent with other details. Go back and start a new Pix.',
    'validation' => 'Some details are not valid. Check them and try again.',
    _ => 'Something went wrong (HTTP $status). Try again.',
  };

  static const sessionEndedMessage = 'Your session ended. Sign in again.';

  @override
  String toString() => 'ApiProblem($status, $slug, $detail)';
}
