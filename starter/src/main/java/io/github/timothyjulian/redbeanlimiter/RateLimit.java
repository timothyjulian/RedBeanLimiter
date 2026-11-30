package io.github.timothyjulian.redbeanlimiter;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Applies a shared Redis quota before a Spring-proxied method executes. */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {

    /** {@return the policy name} Methods using the same name and key share a quota. */
    String value();

    /**
     * {@return a SpEL expression for a nonblank partition key, or an empty string for one shared counter}
     * For example, {@code #p0} uses the first method argument.
     */
    String key() default "";

    /** {@return the inline permit count} Leave both inline fields at their defaults to use a named policy. */
    int permits() default 0;

    /** {@return the inline window as a Spring Boot duration such as {@code 10s} or {@code PT1M}} */
    String window() default "";
}
