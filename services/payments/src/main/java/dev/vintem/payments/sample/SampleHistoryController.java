package dev.vintem.payments.sample;

import dev.vintem.payments.merchant.CurrentMerchant;
import dev.vintem.payments.merchant.Merchant;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Sandbox only (vintem.payments.sample-history.enabled): the merchant's generated sample history (ADR 0024). */
@RestController
@ConditionalOnProperty("vintem.payments.sample-history.enabled")
@Tag(name = "Sample history", description = "Sandbox only: weeks of generated sample payments, consistent with the ledger.")
public class SampleHistoryController {

    /** Both optional; they apply only when the merchant has no history yet. */
    public record CreateRequest(Long seed, Integer days) {}

    private final SampleHistoryService service;
    private final SampleHistoryRepository repository;

    public SampleHistoryController(SampleHistoryService service, SampleHistoryRepository repository) {
        this.service = service;
        this.repository = repository;
    }

    @Operation(summary = "Write the merchant's sample history, or return the one it has",
            description = "201 when this call wrote it, 200 when it existed. Only a merchant without payments can get one "
                    + "(409 sample-history-unavailable otherwise). seed reproduces an earlier history; days is 1 to 90 "
                    + "(default: 30 to 90, picked by the seed). The days end yesterday, in America/Sao_Paulo.")
    @PostMapping("/sample-history")
    public ResponseEntity<SampleHistory> create(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestBody(required = false) CreateRequest request) {
        var body = request == null ? new CreateRequest(null, null) : request;
        var result = service.create(merchant, body.seed(), body.days());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.history());
    }

    @Operation(summary = "The merchant's sample history (404 when it has none)")
    @GetMapping("/sample-history")
    public ResponseEntity<SampleHistory> get(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant) {
        return ResponseEntity.of(repository.find(merchant.id()));
    }
}
