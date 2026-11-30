package io.github.timothyjulian.redbeanlimiter.example;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import io.github.timothyjulian.redbeanlimiter.DynamicRateLimitSourceData;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Component
class CatalogRateLimitSourceData implements DynamicRateLimitSourceData {

    private static final Base64.Encoder KEY_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final Environment environment;

    CatalogRateLimitSourceData(Environment environment) {
        this.environment = environment;
    }

    @Override
    public String getKey(String sourceContext) {
        var attributes = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
        var headers = attributes.getRequest().getHeaders("X-Demo-Reader");
        String reader = String.join(",", Collections.list(headers));
        if (reader.isBlank()) {
            return reader;
        }
        String prefix = environment.getProperty("redbeanlimiter.key-prefix", "redbeanlimiter");
        String partition = KEY_ENCODER.encodeToString(reader.getBytes(StandardCharsets.UTF_8));
        return prefix + ":" + sourceContext + ":" + partition;
    }

    @Override
    public long getLimit(String sourceContext) {
        return quotaProperty(sourceContext, "permits", Long.class);
    }

    @Override
    public long getWindow(String sourceContext) {
        Duration duration = DurationStyle.detectAndParse(quotaProperty(sourceContext, "window", String.class));
        // Return an invalid window so the starter rejects fractional milliseconds before the method runs.
        return duration.getNano() % 1_000_000 == 0 ? duration.toMillis() : 0;
    }

    @Override
    public TimeUnit getTimeUnit(String sourceContext) {
        return TimeUnit.MILLISECONDS;
    }

    private <T> T quotaProperty(String sourceContext, String field, Class<T> type) {
        T value = environment.getProperty(sourceContext + ".quota." + field, type);
        return value != null ? value
                : environment.getRequiredProperty("redbeanlimiter.policies." + sourceContext + "." + field, type);
    }
}
