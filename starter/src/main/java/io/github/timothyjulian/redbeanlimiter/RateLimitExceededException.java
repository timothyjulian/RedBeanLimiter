package io.github.timothyjulian.redbeanlimiter;

import java.time.Duration;

/** The current window has no permits left for this call. */
public final class RateLimitExceededException extends RuntimeException {

    private final String policy;
    private final Duration retryAfter;

    public RateLimitExceededException(String policy, Duration retryAfter) {
        super("Rate limit exceeded for policy " + policy);
        this.policy = policy;
        this.retryAfter = retryAfter;
    }

    public String getPolicy() {
        return policy;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }
}
