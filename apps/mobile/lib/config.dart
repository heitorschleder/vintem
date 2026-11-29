/// Wallet service base URL, set at build time:
/// `--dart-define=WALLET_URL=http://10.0.2.2:8413` for the Android emulator.
const walletUrl = String.fromEnvironment('WALLET_URL', defaultValue: 'http://localhost:8413');
