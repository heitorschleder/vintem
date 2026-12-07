package dev.vintem.wallet.error;

import dev.vintem.wallet.ledger.LedgerUnavailableException;
import dev.vintem.wallet.payments.PaymentsRejectedException;
import dev.vintem.wallet.payments.PaymentsUnavailableException;
import java.net.URI;
import java.util.stream.Collectors;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class ProblemHandler extends ResponseEntityExceptionHandler {

    private static final String TYPE_BASE = "https://vintem.dev/problems/";

    public static ProblemDetail problem(HttpStatusCode status, String slug, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_BASE + slug));
        return problem;
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception e) {
        logger.error("Unhandled error", e);
        return ResponseEntity.internalServerError()
                .body(problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal", "the wallet service could not complete the request"));
    }

    @ExceptionHandler(WalletException.class)
    ResponseEntity<ProblemDetail> handleWallet(WalletException e) {
        var response = ResponseEntity.status(e.status());
        if (e.retryAfterSeconds() != null) {
            response.header(HttpHeaders.RETRY_AFTER, String.valueOf(e.retryAfterSeconds()));
        }
        ProblemDetail body = problem(e.status(), e.slug(), e.getMessage());
        e.properties().forEach(body::setProperty);
        return response.body(body);
    }

    /** A transfer is recorded as PENDING; retrying with the same Idempotency-Key finishes it. */
    @ExceptionHandler(LedgerUnavailableException.class)
    ResponseEntity<ProblemDetail> handleLedgerUnavailable(LedgerUnavailableException e) {
        logger.warn(e.getMessage(), e);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "2")
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, "ledger-unavailable",
                        "the ledger is unavailable; retry shortly (a transfer with the same Idempotency-Key)"));
    }

    /** A charge payment is recorded as PENDING; retrying with the same Idempotency-Key finishes it. */
    @ExceptionHandler(PaymentsUnavailableException.class)
    ResponseEntity<ProblemDetail> handlePaymentsUnavailable(PaymentsUnavailableException e) {
        logger.warn(e.getMessage(), e);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "2")
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, "payments-unavailable",
                        "payments is unavailable; retry shortly (a payment with the same Idempotency-Key)"));
    }

    /**
     * Payments refused the wallet itself (wrong token, rail off): a configuration error. Holders see the
     * service as unavailable; a charge payment that reached this point is already FAILED and released.
     */
    @ExceptionHandler(PaymentsRejectedException.class)
    ResponseEntity<ProblemDetail> handlePaymentsRejected(PaymentsRejectedException e) {
        logger.error(e.getMessage(), e);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "2")
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, "payments-unavailable",
                        "payments is unavailable; retry shortly"));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .sorted()
                .collect(Collectors.joining("; "));
        return ResponseEntity.unprocessableEntity()
                .body(problem(HttpStatus.UNPROCESSABLE_ENTITY, "validation", detail));
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.unprocessableEntity()
                .body(problem(HttpStatus.UNPROCESSABLE_ENTITY, "validation", "request body is not valid JSON for this endpoint"));
    }

    @Override
    protected ResponseEntity<Object> handleServletRequestBindingException(
            ServletRequestBindingException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "validation", e.getMessage()));
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.unprocessableEntity().body(problem(HttpStatus.UNPROCESSABLE_ENTITY, "validation",
                e.getPropertyName() + " has an invalid value: " + e.getValue()));
    }
}
