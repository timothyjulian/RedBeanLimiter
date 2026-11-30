package io.github.timothyjulian.redbeanlimiter.example;

import java.util.concurrent.TimeUnit;

import io.github.timothyjulian.redbeanlimiter.DynamicRateLimitSourceData;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Component
class CatalogRateLimitSourceData implements DynamicRateLimitSourceData {

    private final Environment environment;

    CatalogRateLimitSourceData(Environment environment) {
        this.environment = environment;
    }

    @Override
    public String getKey(String sourceContext) {
        var attributes = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
        String reader = attributes.getRequest().getHeader("X-Demo-Reader");
        if (reader == null || reader.isBlank()) {
            return reader;
        }
        String prefix = environment.getProperty("redbeanlimiter.key-prefix", "redbeanlimiter");
        return prefix + ":reader:" + sourceContext + ":" + reader;
    }

    @Override
    public long getLimit(String sourceContext) {
        return environment.getRequiredProperty("redbeanlimiter.policies." + sourceContext + ".permits", Long.class);
    }

    @Override
    public long getWindow(String sourceContext) {
        String window = environment.getRequiredProperty("redbeanlimiter.policies." + sourceContext + ".window");
        return DurationStyle.detectAndParse(window).toMillis();
    }

    @Override
    public TimeUnit getTimeUnit(String sourceContext) {
        return TimeUnit.MILLISECONDS;
    }
}
