package io.github.timothyjulian.redbeanlimiter;

/** Looks up a named policy. Register a Spring bean to supply policies from the application. */
@FunctionalInterface
public interface RateLimitPolicyProvider {

    /**
     * {@return the current policy or {@code null} if the name is unknown}
     * @param name policy name from {@link RateLimit#value()}
     */
    RateLimitPolicy findPolicy(String name);
}
