package dev.vintem.payments.webhook;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.stereotype.Component;

/** One signed POST to a merchant endpoint. The response body is ignored; only the status counts. */
@Component
class WebhookSender {

    record Result(Integer status, String error, long durationMs) {
        boolean succeeded() {
            return status != null && status >= 200 && status < 300;
        }
    }

    private final HttpClient http;
    private final WebhookProperties properties;

    WebhookSender(WebhookProperties properties) {
        this.properties = properties;
        this.http = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    Result send(WebhookDelivery delivery, Instant now) {
        long timestamp = now.getEpochSecond();
        String id = delivery.eventId().toString();
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(delivery.url()))
                    .timeout(properties.requestTimeout())
                    .header("content-type", "application/json")
                    .header("user-agent", "Vintem-Webhooks/1")
                    .header("webhook-id", id)
                    .header("webhook-timestamp", Long.toString(timestamp))
                    .header("webhook-signature", WebhookSignature.sign(delivery.secret(), id, timestamp, delivery.payload()))
                    .POST(HttpRequest.BodyPublishers.ofString(delivery.payload()))
                    .build();
        } catch (IllegalArgumentException e) {
            return new Result(null, "invalid url: " + e.getMessage(), 0);
        }
        long started = System.nanoTime();
        // HttpRequest.timeout only covers the wait for the response headers. A receiver that sends
        // headers and then trickles the body would hold the dispatcher forever, so the whole
        // exchange gets a deadline and is cancelled when it passes.
        CompletableFuture<HttpResponse<Void>> exchange = http.sendAsync(request, HttpResponse.BodyHandlers.discarding());
        try {
            HttpResponse<Void> response = exchange.get(properties.requestTimeout().toMillis(), TimeUnit.MILLISECONDS);
            return new Result(response.statusCode(), null, elapsedMs(started));
        } catch (TimeoutException e) {
            exchange.cancel(true);
            return new Result(null, "timed out after " + properties.requestTimeout().toSeconds() + "s", elapsedMs(started));
        } catch (ExecutionException e) {
            return new Result(null, describe(e.getCause()), elapsedMs(started));
        } catch (InterruptedException e) {
            exchange.cancel(true);
            Thread.currentThread().interrupt();
            return new Result(null, "interrupted", elapsedMs(started));
        }
    }

    /**
     * What the merchant reads in the delivery log: the exception's simple name and message, without
     * the package. A refused or unreachable endpoint usually carries no message at all.
     */
    static String describe(Throwable cause) {
        String text = cause.getClass().getSimpleName();
        if (cause instanceof ConnectException) {
            text = "connection failed: " + text;
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? text : text + ": " + message;
    }

    private static long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
