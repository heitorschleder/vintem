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

  /// PIX_SENT, PIX_RECEIVED or OTHER.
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

/// A decoded copy-and-paste code: whose key it is and, if fixed, the amount.
class CodeRead {
  const CodeRead({required this.key, required this.amountMinor, required this.recipient});

  factory CodeRead.fromJson(Json json) => CodeRead(
        key: json['key'] as String,
        amountMinor: json['amountMinor'] as int?,
        recipient: Recipient.fromJson(json['recipient'] as Json),
      );

  final String key;
  final int? amountMinor;
  final Recipient recipient;
}
