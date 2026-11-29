package dev.vintem.wallet;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class WalletApplication {

    /** Config lives in wallet.yml so it never collides with the ledger's application.yml in tests. */
    public static final String CONFIG_NAME = "spring.config.name=wallet";

    public static void main(String[] args) {
        new SpringApplicationBuilder(WalletApplication.class).properties(CONFIG_NAME).run(args);
    }
}
