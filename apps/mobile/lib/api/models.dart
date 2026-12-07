/// Wallet API payloads. Amounts are integer centavos; timestamps are parsed
/// from ISO-8601 and kept in UTC (convert with `toLocal()` for display).
library;

typedef Json = Map<String, Object?>;

DateTime _time(Object? value) => DateTime.parse(value as String);
DateTime? _timeOrNull(Object? value) => value == null ? null : _time(value);

class SignInResult {
  const SignInResult({required this.token, required this.holderName});

  factory SignInResult.fromJson(Json json) => SignInResult(
        token: json['token'] as String,
        holderName: (json['holder'] as Json)['name'] as String,
      );

  final String token;
  final String holderName;
}

class PixKey {
  const PixKey({required this.key, required this.type});

  factory PixKey.fromJson(Json json) => PixKey(key: json['key'] as String, type: json['type'] as String);

  final String key;

  /// CPF, EMAIL, PHONE or RANDOM.
  final String type;

  String get typeLabel => switch (type) {
        'CPF' => 'CPF',
        'EMAIL' => 'Email',
        'PHONE' => 'Phone',
        'RANDOM' => 'Random key',
        _ => type,
      };

  /// The key named in a sentence: "Email key", "Random key" (not "Random key key").
  String get keyName => type == 'RANDOM' ? typeLabel : '$typeLabel key';
}

class Me {
  const Me({required this.name, required this.balanceMinor, required this.pixKeys});

  factory Me.fromJson(Json json) => Me(
        name: json['name'] as String,
        balanceMinor: json['balanceMinor'] as int,
        pixKeys: [for (final k in json['pixKeys'] as List<Object?>) PixKey.fromJson(k as Json)],
      );

  final String name;
  final int balanceMinor;
  final List<PixKey> pixKeys;
}

enum Direction { incoming, outgoing }

class StatementLine {
  const StatementLine({
    required this.seq,
    required this.kind,
    required this.title,
    required this.counterpartyName,
    required this.direction,
    required this.amountMinor,
    required this.balanceAfterMinor,
    required this.createdAt,
  });

  factory StatementLine.fromJson(Json json) => StatementLine(
        seq: json['seq'] as int,
        kind: json['kind'] as String,
        title: json['title'] as String,
        counterpartyName: json['counterpartyName'] as String?,
        direction: json['direction'] == 'IN' ? Direction.incoming : Direction.outgoing,
        amountMinor: json['amountMinor'] as int,
        balanceAfterMinor: json['balanceAfterMinor'] as int,
        createdAt: _time(json['createdAt']),
      );

  final int seq;

  /// PIX_SENT, PIX_RECEIVED, CHARGE_PAID (a merchant's charge the holder paid)
  /// or OTHER.
  final String kind;
  final String title;
  final String? counterpartyName;
  final Direction direction;

  /// Always positive; [direction] carries the sign.
  final int amountMinor;
  final int balanceAfterMinor;
  final DateTime createdAt;
}

class StatementPage {
  const StatementPage({required this.items, required this.nextBefore});

  factory StatementPage.fromJson(Json json) => StatementPage(
        items: [for (final i in json['items'] as List<Object?>) StatementLine.fromJson(i as Json)],
        nextBefore: json['nextBefore'] as int?,
      );

  final List<StatementLine> items;

  /// Cursor for the next (older) page; null when there is none.
  final int? nextBefore;
}

/// Who a Pix goes to, as the wallet shows it before sending.
class Recipient {
  const Recipient({required this.name, required this.maskedDocument});

  factory Recipient.fromJson(Json json) =>
      Recipient(name: json['name'] as String, maskedDocument: json['maskedDocument'] as String);

  final String name;

  /// CPF with only digits 4-9 visible, e.g. `***.444.777-**`.
  final String maskedDocument;
}

/// Result of looking up a Pix key: the key as the wallet stores it (CPF as
/// digits, phone as +55 and digits, email and random key lower-cased) and who
/// owns it.
class KeyOwner {
  const KeyOwner({required this.key, required this.type, required this.recipient});

  factory KeyOwner.fromJson(Json json) =>
      KeyOwner(key: json['key'] as String, type: json['type'] as String, recipient: Recipient.fromJson(json));

  final String key;
  final String type;
  final Recipient recipient;
}

class Transfer {
  const Transfer({
    required this.id,
    required this.status,
    required this.amountMinor,
    required this.description,
    required this.recipient,
    required this.recipientKey,
    required this.createdAt,
    required this.completedAt,
  });

  factory Transfer.fromJson(Json json) {
    final recipient = json['recipient'] as Json;
    return Transfer(
      id: json['id'] as String,
      status: json['status'] as String,
      amountMinor: json['amountMinor'] as int,
      description: json['description'] as String?,
      recipient: Recipient.fromJson(recipient),
      recipientKey: recipient['key'] as String,
      createdAt: _time(json['createdAt']),
      completedAt: _timeOrNull(json['completedAt']),
    );
  }

  final String id;

  /// PENDING, COMPLETED or FAILED.
  final String status;
  final int amountMinor;
  final String? description;
  final Recipient recipient;
  final String recipientKey;
  final DateTime createdAt;
  final DateTime? completedAt;
}

class PixCode {
  const PixCode({required this.copyPaste, required this.key});

  factory PixCode.fromJson(Json json) => PixCode(copyPaste: json['copyPaste'] as String, key: json['key'] as String);

  final String copyPaste;
  final String key;
}

/// A decoded copy-and-paste code. [kind] `TRANSFER` is another holder's code
/// ([recipient] is set, paid with a transfer); `CHARGE` is a merchant's Pix
/// charge ([charge] is set, paid with [ChargePayment]).
class CodeRead {
  const CodeRead({required this.kind, required this.key, required this.amountMinor, this.recipient, this.charge});

  factory CodeRead.fromJson(Json json) => CodeRead(
        kind: json['kind'] as String,
        key: json['key'] as String,
        amountMinor: json['amountMinor'] as int?,
        recipient: json['recipient'] == null ? null : Recipient.fromJson(json['recipient'] as Json),
        charge: json['charge'] == null ? null : ChargeInfo.fromJson(json['charge'] as Json),
      );

  final String kind;
  final String key;
  final int? amountMinor;
  final Recipient? recipient;
  final ChargeInfo? charge;

  bool get isCharge => kind == 'CHARGE';
}

/// A merchant's Pix charge as payments holds it. The amount is the
/// merchant's; the holder cannot change it.
class ChargeInfo {
  const ChargeInfo({
    required this.txid,
    required this.merchantName,
    required this.amountMinor,
    required this.status,
    required this.expiresAt,
  });

  factory ChargeInfo.fromJson(Json json) => ChargeInfo(
        txid: json['txid'] as String,
        merchantName: json['merchantName'] as String,
        amountMinor: json['amountMinor'] as int,
        status: json['status'] as String,
        expiresAt: _time(json['expiresAt']),
      );

  final String txid;
  final String merchantName;
  final int amountMinor;

  /// PENDING (payable), PAID, EXPIRED, or a later state (refunded).
  final String status;
  final DateTime expiresAt;

  bool get payable => status == 'PENDING';
}

/// The holder's payment of a merchant's charge.
class ChargePayment {
  const ChargePayment({
    required this.id,
    required this.status,
    required this.txid,
    required this.paymentId,
    required this.merchantName,
    required this.amountMinor,
    required this.createdAt,
    required this.completedAt,
  });

  factory ChargePayment.fromJson(Json json) => ChargePayment(
        id: json['id'] as String,
        status: json['status'] as String,
        txid: json['txid'] as String,
        paymentId: json['paymentId'] as String,
        merchantName: json['merchantName'] as String,
        amountMinor: json['amountMinor'] as int,
        createdAt: _time(json['createdAt']),
        completedAt: _timeOrNull(json['completedAt']),
      );

  final String id;

  /// PENDING, COMPLETED or FAILED.
  final String status;
  final String txid;
  final String paymentId;
  final String merchantName;
  final int amountMinor;
  final DateTime createdAt;
  final DateTime? completedAt;
}
