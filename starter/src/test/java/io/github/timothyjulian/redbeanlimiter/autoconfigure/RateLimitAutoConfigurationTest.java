package io.github.timothyjulian.redbeanlimiter.autoconfigure;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.github.timothyjulian.redbeanlimiter.DynamicRateLimit;
import io.github.timothyjulian.redbeanlimiter.DynamicRateLimitSourceData;
import io.github.timothyjulian.redbeanlimiter.RateLimit;
import io.github.timothyjulian.redbeanlimiter.RateLimitExceededException;
import io.github.timothyjulian.redbeanlimiter.RateLimitPolicy;
import io.github.timothyjulian.redbeanlimiter.RateLimitPolicyProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RateLimitAutoConfigurationTest {

    private final ApplicationContextRunner app = new ApplicationContextRunner()
            .withUserConfiguration(TestApplication.class)
            .withBean(StringRedisTemplate.class, () -> mock(StringRedisTemplate.class));

    @Test
    void bindsNamedPolicyAndUsesTheMethodArgumentAsThePartition() {
        app.withPropertyValues(
                "redbeanlimiter.key-prefix=test",
                "redbeanlimiter.policies.catalog.permits=3",
                "redbeanlimiter.policies.catalog.window=4s").run(context -> {
            var redis = context.getBean(StringRedisTemplate.class);
            when(redis.execute(any(), eq(List.of("test:catalog:YW5u")), eq("3"), eq("4000"))).thenReturn(0L);

            assertThat(context.getBean(Catalog.class).browse("ann")).isEqualTo("ann");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "1"})
    void rejectsAnInlineLimitBeforeInvokingTheMethod(String enabled) {
        app.withPropertyValues("redbeanlimiter.enabled=" + enabled).run(context -> {
            var redis = context.getBean(StringRedisTemplate.class);
            when(redis.execute(any(), eq(List.of("redbeanlimiter:featured:")), eq("2"), eq("1000"))).thenReturn(750L);
            var catalog = context.getBean(Catalog.class);

            assertThatThrownBy(catalog::featured)
                    .isInstanceOfSatisfying(RateLimitExceededException.class, error -> {
                        assertThat(error.getPolicy()).isEqualTo("featured");
                        assertThat(error.getRetryAfter()).isEqualTo(Duration.ofMillis(750));
                    });
            assertThat(catalog.calls()).isZero();
        });
    }

    @Test
    void looksUpTheCurrentApplicationPolicyOnEveryCall() {
        var policy = new AtomicReference<>(new RateLimitPolicy(1, Duration.ofSeconds(2)));
        app.withBean(RateLimitPolicyProvider.class, () -> name -> policy.get()).run(context -> {
            var redis = context.getBean(StringRedisTemplate.class);
            var key = List.of("redbeanlimiter:catalog:YW5u");
            when(redis.execute(any(), eq(key), eq("1"), eq("2000"))).thenReturn(0L);
            when(redis.execute(any(), eq(key), eq("5"), eq("3000"))).thenReturn(0L);
            var catalog = context.getBean(Catalog.class);

            catalog.browse("ann");
            policy.set(new RateLimitPolicy(5, Duration.ofSeconds(3)));
            catalog.browse("ann");

            verify(redis).execute(any(), eq(key), eq("1"), eq("2000"));
            verify(redis).execute(any(), eq(key), eq("5"), eq("3000"));
        });
    }

    @Test
    void resolvesTheDynamicKeyAndQuotaForEachCall() throws Throwable {
        var source = mock(DynamicRateLimitSourceData.class);
        when(source.getKey("catalog.live")).thenReturn("reader:ann", "reader:sam");
        when(source.getLimit("catalog.live")).thenReturn(1L, 3_000_000_000L);
        when(source.getWindow("catalog.live")).thenReturn(2L, 400L);
        when(source.getTimeUnit("catalog.live")).thenReturn(TimeUnit.MINUTES, TimeUnit.MILLISECONDS);

        app.withBean(DynamicRateLimitSourceData.class, () -> source).run(context -> {
            var redis = context.getBean(StringRedisTemplate.class);
            when(redis.execute(any(), eq(List.of("reader:ann")), eq("1"), eq("120000"))).thenReturn(0L);
            when(redis.execute(any(), eq(List.of("reader:sam")), eq("3000000000"), eq("400"))).thenReturn(250L);
            var catalog = context.getBean(Catalog.class);

            catalog.dynamic(false);
            assertThatThrownBy(() -> catalog.dynamic(false))
                    .isInstanceOfSatisfying(RateLimitExceededException.class, error -> {
                        assertThat(error.getPolicy()).isEqualTo("catalog.live");
                        assertThat(error.getRetryAfter()).isEqualTo(Duration.ofMillis(250));
                    });
            assertThat(catalog.calls()).isEqualTo(1);
            verify(redis).execute(any(), eq(List.of("reader:ann")), eq("1"), eq("120000"));
        });
    }

    @Test
    void skipsRedisWhenTheDynamicSourceIsMissing() {
        app.run(context -> {
            var catalog = context.getBean(Catalog.class);
            catalog.dynamic(false);
            assertThat(catalog.calls()).isEqualTo(1);
            verify(context.getBean(StringRedisTemplate.class), never())
                    .execute(any(), anyList(), anyString(), anyString());
        });
    }

    @Test
    void skipsRedisWhenTheDynamicSourceCannotReadTheQuota() throws Throwable {
        var source = mock(DynamicRateLimitSourceData.class);
        when(source.getLimit("catalog.live")).thenThrow(new IllegalStateException("Quota configuration unavailable"));
        app.withBean(DynamicRateLimitSourceData.class, () -> source).run(context -> {
            var catalog = context.getBean(Catalog.class);
            catalog.dynamic(false);
            assertThat(catalog.calls()).isEqualTo(1);
            verify(context.getBean(StringRedisTemplate.class), never())
                    .execute(any(), anyList(), anyString(), anyString());
        });
    }

    @Test
    void anInterruptedSourceCancelsTheMethodCall() throws Throwable {
        var source = mock(DynamicRateLimitSourceData.class);
        when(source.getKey("catalog.live")).thenThrow(new InterruptedException("lookup cancelled"));

        app.withBean(DynamicRateLimitSourceData.class, () -> source).run(context -> {
            var catalog = context.getBean(Catalog.class);
            try {
                assertThatThrownBy(() -> catalog.dynamic(false)).isInstanceOf(InterruptedException.class);
                assertThat(Thread.currentThread().isInterrupted()).isTrue();
            } finally {
                Thread.interrupted();
            }
            assertThat(catalog.calls()).isZero();
        });
    }

    @ParameterizedTest
    @CsvSource({
            "' ', 1, 1, SECONDS",
            "reader, 0, 1, SECONDS",
            "reader, 1, 0, SECONDS",
            "reader, 1, 1,",
            "reader, 1, 1500, MICROSECONDS"
    })
    void rejectsInvalidDynamicValuesBeforeRedis(String key, long permits, long window, TimeUnit unit) throws Throwable {
        var source = mock(DynamicRateLimitSourceData.class);
        when(source.getKey("catalog.live")).thenReturn(key);
        when(source.getLimit("catalog.live")).thenReturn(permits);
        when(source.getWindow("catalog.live")).thenReturn(window);
        when(source.getTimeUnit("catalog.live")).thenReturn(unit);

        app.withBean(DynamicRateLimitSourceData.class, () -> source).run(context -> {
            var catalog = context.getBean(Catalog.class);
            assertThatThrownBy(() -> catalog.dynamic(false)).isInstanceOf(IllegalArgumentException.class);
            assertThat(catalog.calls()).isZero();
            verify(context.getBean(StringRedisTemplate.class), never())
                    .execute(any(), anyList(), anyString(), anyString());
        });
    }

    @Test
    void continuesOnDynamicRedisFailureAndDoesNotRetryTheTarget() throws Throwable {
        var source = mock(DynamicRateLimitSourceData.class);
        when(source.getKey("catalog.live")).thenReturn("reader:ann");
        when(source.getLimit("catalog.live")).thenReturn(1L);
        when(source.getWindow("catalog.live")).thenReturn(2L);
        when(source.getTimeUnit("catalog.live")).thenReturn(TimeUnit.SECONDS);

        app.withBean(DynamicRateLimitSourceData.class, () -> source).run(context -> {
            var redis = context.getBean(StringRedisTemplate.class);
            when(redis.execute(any(), eq(List.of("reader:ann")), eq("1"), eq("2000")))
                    .thenThrow(new RedisConnectionFailureException("Redis unavailable"))
                    .thenReturn(0L);
            var catalog = context.getBean(Catalog.class);

            catalog.dynamic(false);
            assertThatThrownBy(() -> catalog.dynamic(true)).isInstanceOf(IllegalStateException.class)
                    .hasMessage("Catalog refresh failed");
            assertThat(catalog.calls()).isEqualTo(2);
        });
    }

    @Test
    void reportsATargetMethodFailureWithoutInvokingItAgain() {
        app.run(context -> {
            var redis = context.getBean(StringRedisTemplate.class);
            when(redis.execute(any(), eq(List.of("redbeanlimiter:failed:")), eq("1"), eq("1000"))).thenReturn(0L);
            var catalog = context.getBean(Catalog.class);

            assertThatThrownBy(catalog::failure).isInstanceOf(IllegalStateException.class)
                    .hasMessage("Catalog refresh failed");
            assertThat(catalog.calls()).isEqualTo(1);
        });
    }

    @Test
    void preventsExecutionWhenRedisIsUnavailable() {
        app.run(context -> {
            var redis = context.getBean(StringRedisTemplate.class);
            when(redis.execute(any(), eq(List.of("redbeanlimiter:featured:")), eq("2"), eq("1000")))
                    .thenThrow(new RedisConnectionFailureException("Redis unavailable"));
            var catalog = context.getBean(Catalog.class);

            assertThatThrownBy(catalog::featured).isInstanceOf(RedisConnectionFailureException.class);
            assertThat(catalog.calls()).isZero();
        });
    }

    @Test
    void reportsUnknownPoliciesBeforeCallingRedis() {
        app.run(context -> {
            assertThatThrownBy(context.getBean(Catalog.class)::unknown)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Missing rate limit policy: missing");
            verify(context.getBean(StringRedisTemplate.class), never())
                    .execute(any(), anyList(), anyString(), anyString());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"false", "0"})
    void disabledLimiterDoesNotCallRedis(String enabled) {
        app.withPropertyValues("redbeanlimiter.enabled=" + enabled).run(context -> {
            assertThat(context.getBean(Catalog.class).featured()).isEqualTo("Juniper lamp");
            verify(context.getBean(StringRedisTemplate.class), never())
                    .execute(any(), anyList(), anyString(), anyString());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid", ""})
    void invalidEnabledFlagFailsStartup(String enabled) {
        app.withPropertyValues("redbeanlimiter.enabled=" + enabled).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining("redbeanlimiter.enabled");
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class TestApplication {

        @Bean
        Catalog catalog() {
            return new Catalog();
        }
    }

    static class Catalog {

        private int calls;

        @RateLimit(value = "catalog", key = "#reader")
        public String browse(String reader) {
            return reader;
        }

        @DynamicRateLimit(sourceContext = "catalog.live", source = DynamicRateLimitSourceData.class)
        public void dynamic(boolean fail) throws InterruptedException {
            calls++;
            if (fail) {
                throw new IllegalStateException("Catalog refresh failed");
            }
        }

        @RateLimit(value = "featured", permits = 2, window = "1s")
        public String featured() {
            calls++;
            return "Juniper lamp";
        }

        @RateLimit(value = "failed", permits = 1, window = "1s")
        public void failure() {
            calls++;
            throw new IllegalStateException("Catalog refresh failed");
        }

        @RateLimit("missing")
        public void unknown() {
            calls++;
        }

        public int calls() {
            return calls;
        }
    }
}
