package io.github.timothyjulian.redbeanlimiter;

import java.util.concurrent.TimeUnit;

/** Resolves a quota from the application's current request or configuration. */
public interface DynamicRateLimitSourceData {

    /** Returns the full, nonblank Redis key. Calls with the same key share a counter. */
    String getKey(String sourceContext) throws Throwable;

    /** Returns the positive number of calls allowed in the current window. */
    long getLimit(String sourceContext) throws Throwable;

    /** Returns the positive length of the window, in the unit returned by {@link #getTimeUnit}. */
    long getWindow(String sourceContext) throws Throwable;

    /** Returns the unit of the window. Redis expiration uses whole milliseconds. */
    TimeUnit getTimeUnit(String sourceContext) throws Throwable;
}
