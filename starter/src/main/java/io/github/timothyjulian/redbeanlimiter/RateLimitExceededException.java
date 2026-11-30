package io.github.timothyjulian.redbeanlimiter;

import java.time.Duration;

/** The current window has no permits left for this call. */
public final class RateLimitExceededException extends RuntimeException {

    /** Policy name or dynamic source context. */
    private final String policy;
    /** Remaining duration of the Redis window at rejection. */
    private final Duration retryAfter;

    /**
     * Describes a call rejected by the limiter.
     * @param policy policy name or dynamic source context
     * @param retryAfter remaining time in the current window
     */
    public RateLimitExceededException(String policy, Duration retryAfter) {
        super("Rate limit exceeded for policy " + policy);
        this.policy = policy;
        this.retryAfter = retryAfter;
    }

    /** {@return the policy name or the dynamic source context for the rejected call} */
    public String getPolicy() {
        return policy;
    }

    /** {@return the remaining time in the window when the call was rejected} */
    public Duration getRetryAfter() {
        return retryAfter;
    }
}
