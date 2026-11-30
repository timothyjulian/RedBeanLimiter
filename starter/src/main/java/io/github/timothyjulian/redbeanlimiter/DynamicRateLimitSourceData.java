package io.github.timothyjulian.redbeanlimiter;

import java.util.concurrent.TimeUnit;

/** Resolves a quota from the application's current request or configuration. */
public interface DynamicRateLimitSourceData {

    /**
     * {@return the full, nonblank Redis key} Calls with the same key share a counter.
     * @param sourceContext context from the annotated method
     * @throws Throwable if the source cannot resolve the key
     */
    String getKey(String sourceContext) throws Throwable;

    /**
     * {@return the positive number of calls allowed in the current window}
     * @param sourceContext context from the annotated method
     * @throws Throwable if the source cannot resolve the limit
     */
    long getLimit(String sourceContext) throws Throwable;

    /**
     * {@return the positive length of the window in the unit returned by {@link #getTimeUnit}}
     * @param sourceContext context from the annotated method
     * @throws Throwable if the source cannot resolve the window
     */
    long getWindow(String sourceContext) throws Throwable;

    /**
     * {@return the unit of the window} The duration must be a whole number of milliseconds.
     * @param sourceContext context from the annotated method
     * @throws Throwable if the source cannot resolve the unit
     */
    TimeUnit getTimeUnit(String sourceContext) throws Throwable;
}
