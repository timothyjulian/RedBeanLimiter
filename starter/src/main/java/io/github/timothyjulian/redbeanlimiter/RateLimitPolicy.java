package io.github.timothyjulian.redbeanlimiter;

import java.time.Duration;

/**
 * A quota applied to a fixed window.
 * @param permits positive number of calls allowed per window
 * @param window positive duration representable in whole milliseconds
 */
public record RateLimitPolicy(int permits, Duration window) {

    /**
     * Creates a fixed-window quota.
     * @param permits number of calls allowed per window
     * @param window duration of the window
     * @throws IllegalArgumentException if the count or duration is invalid
     */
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
