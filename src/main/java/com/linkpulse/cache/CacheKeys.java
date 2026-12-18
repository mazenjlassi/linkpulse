package com.linkpulse.cache;

import java.time.LocalDate;

/**
 * Every Redis key used by the application, in one place.
 *
 * <pre>
 * url:{shortCode}                                  JSON CachedUrl (redirect cache)
 * lock:url:{shortCode}                             stampede-protection lock (short PX)
 * rl:url-create:{userId}                           token-bucket hash (rate limiting)
 * analytics:user:{userId}:version                  cache generation counter
 * analytics:link:{linkId}:v{n}:{from}:{to}         cached link analytics
 * analytics:user:{userId}:v{n}:dashboard:{from}:{to} cached dashboard
 * </pre>
 */
public final class CacheKeys {

    private CacheKeys() {
    }

    public static String url(String shortCode) {
        return "url:" + shortCode;
    }

    public static String urlLock(String shortCode) {
        return "lock:url:" + shortCode;
    }

    public static String urlCreateRateLimit(Long userId) {
        return "rl:url-create:" + userId;
    }

    public static String analyticsVersion(Long userId) {
        return "analytics:user:" + userId + ":version";
    }

    public static String analyticsLink(Long linkId, long version, LocalDate from, LocalDate to) {
        return "analytics:link:" + linkId + ":v" + version + ":" + from + ":" + to;
    }

    public static String analyticsDashboard(Long userId, long version, LocalDate from, LocalDate to) {
        return "analytics:user:" + userId + ":v" + version + ":dashboard:" + from + ":" + to;
    }
}
