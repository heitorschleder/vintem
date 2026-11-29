package dev.vintem.payments;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class PaymentsApplication {

    /** Config lives in payments.yml so it never collides with the ledger's application.yml in tests. */
    public static final String CONFIG_NAME = "spring.config.name=payments";

    public static void main(String[] args) {
        new SpringApplicationBuilder(PaymentsApplication.class).properties(CONFIG_NAME).run(args);
    }
}
