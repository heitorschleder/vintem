package dev.vintem.ledger.entry;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FingerprintTest {

    @Test
    void descriptionCannotImitateAPosting() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        var first = new PostingRequest(a, Direction.DEBIT, 5, "BRL");
        var second = new PostingRequest(b, Direction.CREDIT, 5, "BRL");
        var third = new PostingRequest(a, Direction.CREDIT, 0, "BRL");
        String firstLine = a + "|DEBIT|5|BRL";

        var honest = new JournalEntryRequest("x", List.of(first, second, third));
        var crafted = new JournalEntryRequest("x\n" + firstLine, List.of(second, third));

        assertThat(PostingService.fingerprint(crafted)).isNotEqualTo(PostingService.fingerprint(honest));
    }

    @Test
    void sameRequestHasSameFingerprint() {
        UUID a = UUID.randomUUID();
        var request = new JournalEntryRequest("d", List.of(new PostingRequest(a, Direction.DEBIT, 1, "BRL")));

        assertThat(PostingService.fingerprint(request))
                .isEqualTo(PostingService.fingerprint(new JournalEntryRequest("d", List.copyOf(request.postings()))));
    }
}
