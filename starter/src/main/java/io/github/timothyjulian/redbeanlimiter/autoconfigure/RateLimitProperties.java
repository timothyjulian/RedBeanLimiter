package io.github.timothyjulian.redbeanlimiter.autoconfigure;

import java.util.Map;

import io.github.timothyjulian.redbeanlimiter.RateLimitPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("redbeanlimiter")
record RateLimitProperties(
        @DefaultValue("redbeanlimiter") String keyPrefix,
        Map<String, RateLimitPolicy> policies) {

    RateLimitProperties {
        if (keyPrefix.isBlank()) {
            throw new IllegalArgumentException("redbeanlimiter.key-prefix must not be blank");
        }
        policies = policies == null ? Map.of() : Map.copyOf(policies);
    }
}
