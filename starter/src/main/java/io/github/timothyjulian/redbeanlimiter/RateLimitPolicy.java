package io.github.timothyjulian.redbeanlimiter;

import java.time.Duration;

/** The number of permitted calls and the length of their fixed window. */
public record RateLimitPolicy(int permits, Duration window) {

    public RateLimitPolicy {
        if (permits < 1) {
            throw new IllegalArgumentException("Rate limit permits must be positive");
        }
        if (window == null || window.isNegative() || window.isZero() || window.getNano() % 1_000_000 != 0) {
            throw new IllegalArgumentException("Rate limit window must be a positive whole number of milliseconds");
        }
        try {
            window.toMillis();
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("Rate limit window is too large", overflow);
        }
    }
}
