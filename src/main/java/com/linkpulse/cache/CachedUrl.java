package com.linkpulse.cache;

import java.time.Instant;

/**
 * Value stored under {@code url:{shortCode}}.
 * <p>
 * A negative entry ({@code found = false}) is cached briefly so scans for non-existent codes do not
 * reach PostgreSQL on every request. {@code active} and {@code expiresAt} are part of the cached value
 * so the hot path can reject disabled or expired links without hitting the database.
 */
public record CachedUrl(
        boolean found,
        Long id,
        String originalUrl,
        boolean active,
        Instant expiresAt
) {
    public static CachedUrl found(Long id, String originalUrl, boolean active, Instant expiresAt) {
        return new CachedUrl(true, id, originalUrl, active, expiresAt);
    }

    public static CachedUrl notFound() {
        return new CachedUrl(false, null, null, false, null);
    }

    public boolean isExpiredAt(Instant now) {
        return expiresAt != null && !expiresAt.isAfter(now);
    }
}
