package dev.vintem.payments.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ConnectException;
import org.junit.jupiter.api.Test;

class WebhookSenderTest {

    @Test
    void connectionFailuresAreNamedWithoutThePackage() {
        assertThat(WebhookSender.describe(new ConnectException())).isEqualTo("connection failed: ConnectException");
        assertThat(WebhookSender.describe(new ConnectException("Connection refused")))
                .isEqualTo("connection failed: ConnectException: Connection refused");
    }

    @Test
    void otherFailuresKeepTheirNameAndMessage() {
        assertThat(WebhookSender.describe(new IOException("connection reset"))).isEqualTo("IOException: connection reset");
        assertThat(WebhookSender.describe(new IOException(" "))).isEqualTo("IOException");
    }
}
