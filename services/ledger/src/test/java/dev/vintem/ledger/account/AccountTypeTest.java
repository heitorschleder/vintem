package dev.vintem.ledger.account;

import static org.assertj.core.api.Assertions.assertThat;

import dev.vintem.ledger.entry.Direction;
import org.junit.jupiter.api.Test;

class AccountTypeTest {

    @Test
    void assetsAndExpensesGrowWithDebits() {
        assertThat(AccountType.ASSET.normalSide()).isEqualTo(Direction.DEBIT);
        assertThat(AccountType.EXPENSE.normalSide()).isEqualTo(Direction.DEBIT);
    }

    @Test
    void liabilitiesEquityAndRevenueGrowWithCredits() {
        assertThat(AccountType.LIABILITY.normalSide()).isEqualTo(Direction.CREDIT);
        assertThat(AccountType.EQUITY.normalSide()).isEqualTo(Direction.CREDIT);
        assertThat(AccountType.REVENUE.normalSide()).isEqualTo(Direction.CREDIT);
    }
}
