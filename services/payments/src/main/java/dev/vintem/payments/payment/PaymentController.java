package dev.vintem.payments.payment;

import dev.vintem.payments.error.PaymentException;
import dev.vintem.payments.idempotency.IdempotentResponse;
import dev.vintem.payments.merchant.CurrentMerchant;
import dev.vintem.payments.merchant.Merchant;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.io.OutputStreamWriter;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * Every request acts for the merchant of its API key. Every POST needs an {@code Idempotency-Key}. A repeated key returns the first response again
 * with {@code Idempotent-Replayed: true}.
 */
@RestController
@RequestMapping("/payments")
@Tag(name = "Payments", description = "Pix charges and card payments of the API key's merchant.")
public class PaymentController {

    // The money-moving endpoints return the stored response JSON as a String (so a replay is byte for
    // byte the first answer); these annotations say what that JSON is. A replay repeats the first
    // response's status too, so it is documented under the same code.
    private static final String REPLAY_HEADER = "`true` when this is a replay of the first response for the Idempotency-Key";

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    @ApiResponse(responseCode = "201", description = "Payment created, or the replay of the first response for this key",
            headers = @Header(name = "Idempotent-Replayed", description = REPLAY_HEADER,
                    schema = @Schema(type = "string", allowableValues = "true")),
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = PaymentResponse.class)))
    @interface CreatesPayment {}

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    @ApiResponse(responseCode = "200", description = "The payment after the operation, or the replay of the first response for this key",
            headers = @Header(name = "Idempotent-Replayed", description = REPLAY_HEADER,
                    schema = @Schema(type = "string", allowableValues = "true")),
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = PaymentResponse.class)))
    @interface UpdatesPayment {}

    private static final int MAX_KEY_LENGTH = 255;

    private final PaymentService service;
    private final ReportService reports;
    /** Rows read per query while exporting. */
    private final int exportPageSize;

    public PaymentController(PaymentService service, ReportService reports,
            @Value("${vintem.payments.export.page-size:500}") int exportPageSize) {
        this.service = service;
        this.reports = reports;
        this.exportPageSize = exportPageSize;
    }

    @Operation(summary = "Authorize a card payment (capture it later with /capture)")
    @CreatesPayment
    @PostMapping("/card")
    public ResponseEntity<String> createCard(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreateCardPaymentRequest request) {
        return respond(service.createCard(merchant, checked(key), request));
    }

    @Operation(summary = "Create a Pix charge (QR code / copy-and-paste)")
    @CreatesPayment
    @PostMapping("/pix")
    public ResponseEntity<String> createPix(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CreatePixChargeRequest request) {
        return respond(service.createPix(merchant, checked(key), request));
    }

    @Operation(summary = "List payments, newest first (cursor pagination)",
            description = "from and to filter by creation time ([from, to)); status is the status the payment shows, so "
                    + "EXPIRED finds Pix charges past their expiry.")
    @GetMapping
    public PaymentPage list(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestParam(defaultValue = "20") int limit, @RequestParam(required = false) UUID startingAfter,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String method, @RequestParam(required = false) String status) {
        return service.list(merchant, limit, startingAfter, PaymentFilter.of(from, to, method, status));
    }

    @Operation(summary = "Download the payments matching the list filters as CSV, newest first",
            description = "Columns: " + PaymentCsv.HEADER + ". Brazilian spreadsheet format: fields separated by ';', amounts "
                    + "with a decimal comma (1234,50), created_at as dd/mm/aaaa hh:mm:ss in timeZone. Text that starts like a "
                    + "spreadsheet formula gets a leading apostrophe. The file starts with a UTF-8 byte order mark.")
    @ApiResponse(responseCode = "200", description = "The CSV, streamed",
            content = @Content(mediaType = "text/csv", schema = @Schema(type = "string")))
    @GetMapping(value = "/export", produces = "text/csv")
    public ResponseEntity<StreamingResponseBody> export(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String method, @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "America/Sao_Paulo") String timeZone) {
        PaymentFilter filter = PaymentFilter.of(from, to, method, status);
        ZoneId zone = ReportService.zone(timeZone);
        StreamingResponseBody body = out -> {
            var writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            // The byte order mark makes spreadsheet apps read UTF-8 (accented descriptions) correctly.
            writer.write(PaymentCsv.BOM + PaymentCsv.HEADER + "\r\n");
            service.export(merchant, filter, exportPageSize, rows -> {
                writer.write(PaymentCsv.rows(rows, zone));
                writer.flush();
            });
            writer.flush();
        };
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"payments.csv\"")
                .body(body);
    }

    @Operation(summary = "Counts, captured volume and refunds over a period, in one currency")
    @GetMapping("/summary")
    public PaymentSummary summary(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "BRL") String currency) {
        return service.summary(merchant, from, to, currency);
    }

    @Operation(summary = "Payments per day, method mix, card declines and refunds over up to 92 days, in one currency",
            description = "Days are dates in timeZone, every one listed. Counts go by creation time, money by the time the "
                    + "capture, Pix settlement or refund succeeded.")
    @GetMapping("/report")
    public PaymentReport report(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "America/Sao_Paulo") String timeZone, @RequestParam(defaultValue = "BRL") String currency) {
        return reports.report(merchant, from, to, timeZone, currency);
    }

    @Operation(summary = "Captures, Pix settlement and refunds of a payment, oldest first")
    @GetMapping("/{id}/operations")
    public Map<String, List<OperationView>> operations(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @PathVariable UUID id) {
        return Map.of("data", service.operations(merchant, id));
    }

    @Operation(summary = "Get a payment")
    @GetMapping("/{id}")
    public PaymentResponse get(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant, @PathVariable UUID id) {
        return service.get(merchant, id);
    }

    @Operation(summary = "Capture an authorized card payment, fully or partly")
    @UpdatesPayment
    @PostMapping("/{id}/capture")
    public ResponseEntity<String> capture(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @PathVariable UUID id, @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody(required = false) CaptureRequest request) {
        return respond(service.capture(merchant, id, checked(key), request == null ? new CaptureRequest(null) : request));
    }

    @Operation(summary = "Void an authorized, uncaptured card payment")
    @UpdatesPayment
    @PostMapping("/{id}/void")
    public ResponseEntity<String> voidAuthorization(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @PathVariable UUID id, @RequestHeader("Idempotency-Key") String key) {
        return respond(service.voidAuthorization(merchant, id, checked(key)));
    }

    @Operation(summary = "Refund part or all of a captured card payment or paid Pix charge")
    @UpdatesPayment
    @PostMapping("/{id}/refunds")
    public ResponseEntity<String> refund(@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant,
            @PathVariable UUID id, @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody RefundRequest request) {
        return respond(service.refund(merchant, id, checked(key), request));
    }

    private static String checked(String key) {
        if (key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw PaymentException.invalidIdempotencyKey(MAX_KEY_LENGTH);
        }
        return key;
    }

    private static ResponseEntity<String> respond(IdempotentResponse response) {
        var builder = ResponseEntity.status(response.status()).contentType(MediaType.APPLICATION_JSON);
        if (response.replayed()) {
            builder.header("Idempotent-Replayed", "true");
        }
        return builder.body(response.body());
    }
}
