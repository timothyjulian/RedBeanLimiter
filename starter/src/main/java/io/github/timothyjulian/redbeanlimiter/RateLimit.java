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

    /** Policy name. Methods using the same name and key share a quota. */
    String value();

    /** Optional SpEL expression that returns a nonblank string, such as {@code #p0}. */
    String key() default "";

    /** Inline permit count. Leave both inline fields at their defaults to use a named policy. */
    int permits() default 0;

    /** Inline window as a Spring Boot duration such as {@code 10s} or {@code PT1M}. */
    String window() default "";
}
