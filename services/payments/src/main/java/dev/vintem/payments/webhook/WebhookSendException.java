package dev.vintem.payments.webhook;

/** Marks a failed send on its span; the attempt log keeps the same message. Never thrown. */
class WebhookSendException extends RuntimeException {
    WebhookSendException(String message) {
        super(message, null, false, false);
    }
}
