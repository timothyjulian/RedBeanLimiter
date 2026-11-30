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

    /** {@return the context passed to the source and reported when the quota is exceeded} */
    String sourceContext();

    /** {@return the type of the Spring bean that supplies the key and quota} Use its interface for a JDK proxy. */
    Class<? extends DynamicRateLimitSourceData> source();
}
