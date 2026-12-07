package dev.vintem.wallet.statement;

import dev.vintem.wallet.error.WalletException;
import dev.vintem.wallet.holder.Holder;
import dev.vintem.wallet.ledger.LedgerClient;
import dev.vintem.wallet.ledger.LedgerClient.LedgerLine;
import dev.vintem.wallet.pix.ChargePayment;
import dev.vintem.wallet.pix.ChargePaymentRepository;
import dev.vintem.wallet.pix.PixTransfer;
import dev.vintem.wallet.pix.TransferRepository;
import dev.vintem.wallet.session.CurrentHolder;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The holder's statement: the ledger's postings on their wallet, newest first, with Pix between
 * holders and merchant charges the holder paid named. The wallet is a LIABILITY account, so a ledger CREDIT is money in.
 */
@RestController
public class StatementController {

    public record Statement(List<StatementLine> items, Long nextBefore) {}

    private static final int MAX_LIMIT = 50;

    private final LedgerClient ledger;
    private final TransferRepository transfers;
    private final ChargePaymentRepository charges;

    public StatementController(LedgerClient ledger, TransferRepository transfers, ChargePaymentRepository charges) {
        this.ledger = ledger;
        this.transfers = transfers;
        this.charges = charges;
    }

    @GetMapping("/me/statement")
    public Statement statement(@RequestAttribute(CurrentHolder.ATTRIBUTE) Holder holder,
            @RequestParam(required = false) Long before, @RequestParam(defaultValue = "20") int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw WalletException.validation("limit must be between 1 and " + MAX_LIMIT);
        }
        var page = ledger.statement(holder.ledgerAccountId(), before, limit);
        List<UUID> entries = page.items().stream().map(LedgerLine::entryId).toList();
        Map<UUID, PixTransfer> byEntry = transfers.completedByEntries(entries)
                .stream()
                .collect(Collectors.toMap(PixTransfer::ledgerEntryId, Function.identity()));
        Map<UUID, ChargePayment> chargeByEntry = charges.completedByEntries(entries)
                .stream()
                .collect(Collectors.toMap(ChargePayment::ledgerEntryId, Function.identity()));
        List<StatementLine> items = page.items().stream()
                .map(line -> line(holder, line, byEntry.get(line.entryId()), chargeByEntry.get(line.entryId())))
                .toList();
        return new Statement(items, page.nextBefore());
    }

    private static StatementLine line(Holder holder, LedgerLine line, PixTransfer transfer, ChargePayment charge) {
        var direction = line.direction().equals("CREDIT") ? StatementLine.Direction.IN : StatementLine.Direction.OUT;
        StatementLine.Kind kind;
        String title;
        String counterparty;
        if (charge != null) {
            kind = StatementLine.Kind.CHARGE_PAID;
            title = "Pix payment";
            counterparty = charge.merchantName();
        } else if (transfer == null) {
            kind = StatementLine.Kind.OTHER;
            title = line.description();
            counterparty = null;
        } else if (transfer.holderId().equals(holder.id())) {
            kind = StatementLine.Kind.PIX_SENT;
            title = "Pix sent";
            counterparty = transfer.recipient().name();
        } else {
            kind = StatementLine.Kind.PIX_RECEIVED;
            title = "Pix received";
            counterparty = transfer.senderName();
        }
        return new StatementLine(line.seq(), line.entryId(), kind, title, counterparty, direction, line.amountMinor(),
                line.balanceAfterMinor(), line.createdAt());
    }
}
