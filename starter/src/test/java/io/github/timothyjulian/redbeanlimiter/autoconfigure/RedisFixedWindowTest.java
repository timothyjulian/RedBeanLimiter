package io.github.timothyjulian.redbeanlimiter.autoconfigure;

import java.time.Duration;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import io.github.timothyjulian.redbeanlimiter.RateLimitPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@EnabledIfSystemProperty(named = "redbean.test.redis-port", matches = "[0-9]+")
class RedisFixedWindowTest {

    private final String key = "redbeanlimiter:test:" + UUID.randomUUID();
    private LettuceConnectionFactory firstConnection;
    private LettuceConnectionFactory secondConnection;
    private StringRedisTemplate redis;
    private RedisFixedWindow first;
    private RedisFixedWindow second;

    @BeforeEach
    void connect() {
        int port = Integer.getInteger("redbean.test.redis-port");
        firstConnection = connection(port);
        secondConnection = connection(port);
        redis = new StringRedisTemplate(firstConnection);
        first = new RedisFixedWindow(redis);
        second = new RedisFixedWindow(new StringRedisTemplate(secondConnection));
    }

    @AfterEach
    void disconnect() {
        try {
            redis.delete(key);
        } finally {
            firstConnection.destroy();
            secondConnection.destroy();
        }
    }

    @Test
    void independentClientsShareOneAtomicLimitUnderConcurrency() throws Exception {
        var quota = new RateLimitPolicy(7, Duration.ofSeconds(30));
        var calls = new ArrayList<Callable<Long>>();
        for (int index = 0; index < 32; index++) {
            RedisFixedWindow limiter = index % 2 == 0 ? first : second;
            calls.add(() -> limiter.retryAfterMillis(key, quota));
        }

        var pool = Executors.newFixedThreadPool(8);
        try {
            var results = pool.invokeAll(calls, 10, TimeUnit.SECONDS);
            var retries = new ArrayList<Long>();
            for (var result : results) {
                retries.add(result.get());
            }
            assertThat(retries).filteredOn(retry -> retry == 0).hasSize(7);
            assertThat(retries).filteredOn(retry -> retry > 0).hasSize(25);
            assertThat(redis.opsForValue().get(key)).isEqualTo("7");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void theWindowExpiresEvenWhenCallsAreAdmittedAndRejected() {
        var quota = new RateLimitPolicy(2, Duration.ofSeconds(2));
        assertThat(first.retryAfterMillis(key, quota)).isZero();
        await().atMost(Duration.ofSeconds(2)).until(() -> {
            Long remaining = redis.getExpire(key, TimeUnit.MILLISECONDS);
            return remaining != null && remaining > 0 && remaining < 1_500;
        });

        assertThat(second.retryAfterMillis(key, quota)).isZero();
        assertThat(first.retryAfterMillis(key, quota)).isBetween(1L, 1_500L);
        await().atMost(Duration.ofSeconds(3)).until(() -> Boolean.FALSE.equals(redis.hasKey(key)));
        assertThat(second.retryAfterMillis(key, quota)).isZero();
    }

    @Test
    void comparesLargePermitCountsExactly() {
        long permits = 9_007_199_254_740_993L;
        redis.opsForValue().set(key, Long.toString(permits - 1), Duration.ofSeconds(30));

        assertThat(first.retryAfterMillis(key, permits, 30_000)).isZero();
        assertThat(second.retryAfterMillis(key, permits, 30_000)).isPositive();
        assertThat(redis.opsForValue().get(key)).isEqualTo(Long.toString(permits));
    }

    private static LettuceConnectionFactory connection(int port) {
        var factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", port));
        factory.afterPropertiesSet();
        return factory;
    }
}
