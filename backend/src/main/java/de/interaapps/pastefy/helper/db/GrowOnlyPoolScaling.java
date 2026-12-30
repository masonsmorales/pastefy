package de.interaapps.pastefy.helper.db;

import org.javawebstack.orm.connection.pool.PoolScaling;

/**
 * Database pool size for the ORM's {@code SQLPool}: grows with demand between {@code min} and {@code max}, as the
 * library's {@code MinMaxScaler} does, but never shrinks.
 * <p>
 * The library shrinks the pool by checking that its idle queue isn't empty and then polling it, while other threads
 * take connections from the same queue without that lock. Under a burst of requests the poll can come back empty and
 * the pool throws a {@code NullPointerException}, which fails that request with a 500. A pool that never shrinks never
 * runs that code. It keeps at most {@code max} connections open (the {@code DATABASE_POOL_MAX} setting).
 */
public class GrowOnlyPoolScaling implements PoolScaling {
    private final int min;
    private final int max;

    public GrowOnlyPoolScaling(int min, int max) {
        this.min = Math.max(1, min);
        this.max = Math.max(this.min, max);
    }

    @Override
    public int scale(int current, int inUse) {
        int wanted = Math.max(min, Math.min(max, inUse + 1));
        return Math.max(current, wanted);
    }
}
