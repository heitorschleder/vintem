package dev.vintem.wallet.session;

import io.github.heitorschleder.comporta.FailFastRedisClient;
import io.github.heitorschleder.comporta.FailurePolicy;
import io.github.heitorschleder.comporta.RedisRateLimiter;
import io.lettuce.core.RedisClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class RateLimiterConfig {

    @Bean(destroyMethod = "shutdown")
    RedisClient rateLimiterRedisClient(AddressThrottleProperties properties) {
        return FailFastRedisClient.create(properties.redisUrl(), properties.redisTimeout());
    }

    /**
     * Connects on first use, so the wallet starts while Redis is down. Fails open: the per-CPF lockout in Postgres
     * still bounds guessing on each account, and sign-in does not go down with Redis (ADR 0018).
     */
    @Bean
    RedisRateLimiter rateLimiter(RedisClient rateLimiterRedisClient) {
        return new RedisRateLimiter(rateLimiterRedisClient, "vintem-wallet", FailurePolicy.ALLOW);
    }
}
