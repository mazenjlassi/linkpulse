package com.linkpulse.redirect;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.LongAdder;

/**
 * In-process counters for the redirect cache. Exposed through /api/admin/stats and as Prometheus metrics.
 * (Per-instance counters; aggregate across instances in Prometheus/Grafana.)
 */
@Component
public class RedirectCacheStats {

    private final LongAdder hits = new LongAdder();
    private final LongAdder misses = new LongAdder();
    private final LongAdder dbLoads = new LongAdder();
    private final LongAdder stampedeWaits = new LongAdder();
    private final LongAdder stampedeFallbacks = new LongAdder();
    private final LongAdder cacheErrors = new LongAdder();

    public RedirectCacheStats(MeterRegistry registry) {
        FunctionCounter.builder("linkpulse.cache.redirect.hits", this, RedirectCacheStats::hitsTotal)
                .description("Redirect cache hits").register(registry);
        FunctionCounter.builder("linkpulse.cache.redirect.misses", this, RedirectCacheStats::missesTotal)
                .description("Redirect cache misses").register(registry);
        FunctionCounter.builder("linkpulse.redirect.db.loads", this, RedirectCacheStats::dbLoadsTotal)
                .description("Short-link loads from PostgreSQL").register(registry);
        FunctionCounter.builder("linkpulse.redirect.stampede.waits", this, RedirectCacheStats::stampedeWaitsTotal)
                .description("Requests that waited for another request to populate the cache").register(registry);
        FunctionCounter.builder("linkpulse.redirect.stampede.fallbacks", this, RedirectCacheStats::stampedeFallbacksTotal)
                .description("Waiting requests that fell back to PostgreSQL").register(registry);
        FunctionCounter.builder("linkpulse.cache.errors", this, RedirectCacheStats::cacheErrorsTotal)
                .description("Redis errors observed by the redirect cache").register(registry);
        Gauge.builder("linkpulse.cache.redirect.hit.ratio", this, RedirectCacheStats::hitRatio)
                .description("Redirect cache hit ratio (0..1)").register(registry);
    }

    public void recordHit() {
        hits.increment();
    }

    public void recordMiss() {
        misses.increment();
    }

    public void recordDbLoad() {
        dbLoads.increment();
    }

    public void recordStampedeWait() {
        stampedeWaits.increment();
    }

    public void recordStampedeFallback() {
        stampedeFallbacks.increment();
    }

    public void recordCacheError() {
        cacheErrors.increment();
    }

    public long hitsTotal() {
        return hits.sum();
    }

    public long missesTotal() {
        return misses.sum();
    }

    public long dbLoadsTotal() {
        return dbLoads.sum();
    }

    public long stampedeWaitsTotal() {
        return stampedeWaits.sum();
    }

    public long stampedeFallbacksTotal() {
        return stampedeFallbacks.sum();
    }

    public long cacheErrorsTotal() {
        return cacheErrors.sum();
    }

    public double hitRatio() {
        long hitCount = hits.sum();
        long total = hitCount + misses.sum();
        return total == 0 ? 0.0 : (double) hitCount / total;
    }
}
