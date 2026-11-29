package dev.vintem.ledger.account;

import dev.vintem.ledger.error.LedgerException;
import java.util.Currency;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class AccountService {

    private final AccountRepository accounts;

    public AccountService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public Account create(CreateAccountRequest request) {
        requireIsoCurrency(request.currency());
        return accounts.insert(UUID.randomUUID(), request)
                .orElseThrow(() -> LedgerException.duplicateAccountCode(request.code()));
    }

    public Account get(UUID id) {
        return accounts.findById(id).orElseThrow(() -> LedgerException.accountNotFound(id));
    }

    private static void requireIsoCurrency(String code) {
        try {
            Currency.getInstance(code);
        } catch (IllegalArgumentException e) {
            throw LedgerException.validation("currency " + code + " is not an ISO 4217 code");
        }
    }
}
