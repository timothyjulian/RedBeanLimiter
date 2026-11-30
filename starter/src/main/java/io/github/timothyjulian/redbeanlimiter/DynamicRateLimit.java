package io.github.timothyjulian.redbeanlimiter;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Applies the quota supplied by a Spring bean for each method call. */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface DynamicRateLimit {

    /** Context passed to the source and reported when the quota is exceeded. */
    String sourceContext();

    /** Spring bean that supplies the Redis key and quota. */
    Class<? extends DynamicRateLimitSourceData> source();
}
