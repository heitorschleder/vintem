package dev.vintem.payments.user;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Configuration
class PasswordConfig {

    @Bean
    BCryptPasswordEncoder passwordEncoder(UserProperties properties) {
        return new BCryptPasswordEncoder(properties.bcryptStrength());
    }
}
