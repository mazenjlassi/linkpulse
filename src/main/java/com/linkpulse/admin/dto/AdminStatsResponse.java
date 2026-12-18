package com.linkpulse.admin.dto;

import com.linkpulse.analytics.dto.TopLink;

import java.util.List;

/**
 * System-wide statistics for administrators: database totals, cache effectiveness, click pipeline health
 * and basic Redis server info. Cache/pipeline counters are per application instance since startup.
 */
public record AdminStatsResponse(
        long totalUsers,
        long enabledUsers,
        long totalLinks,
        long activeLinks,
        long totalClicks,
        long clicksToday,
        RedirectCacheInfo redirectCache,
        AnalyticsCacheInfo analyticsCache,
        ClickPipelineInfo clickPipeline,
        RateLimitInfo rateLimiter,
        RedisInfo redis,
        List<TopLink> topLinks
) {
    public record RedirectCacheInfo(
            boolean enabled,
            long hits,
            long misses,
            double hitRatio,
            long dbLoads,
            long stampedeWaits,
            long stampedeFallbacks,
            long cacheErrors
    ) {
    }

    public record AnalyticsCacheInfo(
            long hits,
            long misses,
            double hitRatio
    ) {
    }

    public record ClickPipelineInfo(
            boolean asyncEnabled,
            long recorded,
            long dropped,
            long failed
    ) {
    }

    public record RateLimitInfo(
            long rejected,
            long failOpen
    ) {
    }

    public record RedisInfo(
            String usedMemoryHuman,
            Long connectedClients,
            Long uptimeSeconds
    ) {
    }
}
