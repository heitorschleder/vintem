package dev.vintem.payments.link;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code publicBaseUrl} is where buyers open a link: the dashboard's {@code /pay/} page. The link's id is
 * appended to it, so it ends with a slash.
 */
@ConfigurationProperties("vintem.payments.links")
public record PaymentLinkProperties(String publicBaseUrl) {

    public PaymentLinkProperties {
        if (publicBaseUrl == null || !publicBaseUrl.endsWith("/")) {
            throw new IllegalArgumentException("vintem.payments.links.public-base-url must end with '/'");
        }
    }
}
