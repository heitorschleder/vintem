package dev.vintem.ledger.entry;

import dev.vintem.ledger.error.LedgerException;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/journal-entries")
public class JournalEntryController {

    private static final int MAX_KEY_LENGTH = 255;

    private final PostingService postingService;
    private final JournalEntryRepository entries;

    public JournalEntryController(PostingService postingService, JournalEntryRepository entries) {
        this.postingService = postingService;
        this.entries = entries;
    }

    /** 201 for a new entry; 200 with {@code Idempotent-Replayed: true} when the key was already used. */
    @PostMapping
    public ResponseEntity<JournalEntry> post(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody JournalEntryRequest request) {
        if (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_KEY_LENGTH) {
            throw LedgerException.invalidIdempotencyKey(MAX_KEY_LENGTH);
        }
        PostingService.PostResult result = postingService.post(idempotencyKey, request);
        if (result.replayed()) {
            return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(result.entry());
        }
        return ResponseEntity.created(URI.create("/journal-entries/" + result.entry().id())).body(result.entry());
    }

    @GetMapping("/{id}")
    public JournalEntry get(@PathVariable UUID id) {
        return entries.findById(id).orElseThrow(() -> LedgerException.entryNotFound(id));
    }
}
