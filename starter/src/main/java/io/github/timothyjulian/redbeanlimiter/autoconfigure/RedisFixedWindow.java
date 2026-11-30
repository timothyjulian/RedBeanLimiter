package io.github.timothyjulian.redbeanlimiter.autoconfigure;

import java.util.List;

import io.github.timothyjulian.redbeanlimiter.RateLimitPolicy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

final class RedisFixedWindow {

    private static final RedisScript<Long> ACQUIRE = RedisScript.of(
            new ClassPathResource("redbeanlimiter/acquire.lua"), Long.class);

    private final StringRedisTemplate redis;

    RedisFixedWindow(StringRedisTemplate redis) {
        this.redis = redis;
    }

    long retryAfterMillis(String key, RateLimitPolicy policy) {
        Long result = redis.execute(ACQUIRE, List.of(key), Integer.toString(policy.permits()),
                Long.toString(policy.window().toMillis()));
        if (result == null || result < 0) {
            throw new IllegalStateException("Redis did not return a valid rate limit decision");
        }
        return result;
    }
}
