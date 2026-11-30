package io.github.timothyjulian.redbeanlimiter;

/** Looks up a named policy. Register a Spring bean to supply policies from the application. */
@FunctionalInterface
public interface RateLimitPolicyProvider {

    /** Returns the current policy or {@code null} if the name is unknown. */
    RateLimitPolicy findPolicy(String name);
}
