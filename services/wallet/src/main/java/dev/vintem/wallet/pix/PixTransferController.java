package dev.vintem.wallet.pix;

import dev.vintem.wallet.error.WalletException;
import dev.vintem.wallet.holder.Holder;
import dev.vintem.wallet.session.CurrentHolder;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pix sent by the signed-in holder. A POST needs an {@code Idempotency-Key}; repeating it returns the
 * same transfer with {@code Idempotent-Replayed: true}, and finishes it if the ledger was down.
 */
@RestController
@RequestMapping("/pix/transfers")
public class PixTransferController {

    private static final int MAX_KEY_LENGTH = 255;
    /** Transfers a list returns; the app shows the few still processing, the statement has the rest. */
    private static final int LIST_LIMIT = 10;

    public record Recipient(String name, String maskedDocument, String key) {}

    public record TransferResponse(UUID id, String status, long amountMinor, String currency, String description,
            Recipient recipient, Instant createdAt, Instant completedAt) {

        static TransferResponse of(PixTransfer transfer) {
            return new TransferResponse(transfer.id(), transfer.status().name(), transfer.amountMinor(), TransferService.CURRENCY,
                    transfer.description(),
                    new Recipient(transfer.recipient().name(), transfer.recipient().maskedDocument(), transfer.recipientKey()),
                    transfer.createdAt(), transfer.completedAt());
        }
    }

    public record TransferList(List<TransferResponse> items) {}

    private final TransferService service;

    public PixTransferController(TransferService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<TransferResponse> create(@RequestAttribute(CurrentHolder.ATTRIBUTE) Holder holder,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreateTransferRequest request) {
        if (key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw WalletException.invalidIdempotencyKey(MAX_KEY_LENGTH);
        }
        var result = service.create(holder, key, request);
        var body = TransferResponse.of(result.transfer());
        if (result.replayed()) {
            return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(body);
        }
        return ResponseEntity.status(HttpStatus.CREATED).location(URI.create("/pix/transfers/" + body.id())).body(body);
    }

    /** The holder's own transfers in {@code status}, newest first (at most ten), e.g. those still PENDING. */
    @GetMapping
    public TransferList list(@RequestAttribute(CurrentHolder.ATTRIBUTE) Holder holder, @RequestParam PixTransfer.Status status) {
        return new TransferList(service.list(holder, status, LIST_LIMIT).stream().map(TransferResponse::of).toList());
    }

    @GetMapping("/{id}")
    public TransferResponse get(@RequestAttribute(CurrentHolder.ATTRIBUTE) Holder holder, @PathVariable UUID id) {
        return TransferResponse.of(service.get(holder, id));
    }
}
