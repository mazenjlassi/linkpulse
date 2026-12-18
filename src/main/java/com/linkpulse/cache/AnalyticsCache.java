package com.linkpulse.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.linkpulse.config.AppProperties;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.atomic.LongAdder;

/**
 * JSON cache for expensive analytics responses plus the per-user version counter used for explicit invalidation.
 * <p>
 * Keys embed the user's current analytics version ({@code v{n}}). Mutations (update/delete/disable a link) increment
 * the version, which instantly makes every older analytics entry unreachable; those entries then age out via TTL.
 * New clicks do not bump the version — click-driven freshness is bounded by the short analytics TTL instead, so a
 * busy account does not invalidate its dashboards on every single click.
 */
@Component
public class AnalyticsCache {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsCache.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final AppProperties properties;
    private final LongAdder hits = new LongAdder();
    private final LongAdder misses = new LongAdder();

    public AnalyticsCache(StringRedisTemplate redis, ObjectMapper objectMapper, AppProperties properties,
                          MeterRegistry registry) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.properties = properties;
        FunctionCounter.builder("linkpulse.cache.analytics.hits", this, AnalyticsCache::hitsTotal)
                .description("Analytics cache hits").register(registry);
        FunctionCounter.builder("linkpulse.cache.analytics.misses", this, AnalyticsCache::missesTotal)
                .description("Analytics cache misses").register(registry);
        Gauge.builder("linkpulse.cache.analytics.hit.ratio", this, AnalyticsCache::hitRatio)
                .description("Analytics cache hit ratio (0..1)").register(registry);
    }

    public long currentVersion(Long userId) {
        try {
            String value = redis.opsForValue().get(CacheKeys.analyticsVersion(userId));
            return value == null ? 0L : Long.parseLong(value);
        } catch (NumberFormatException | DataAccessException ex) {
            log.warn("Could not read analytics version for user {}: {}", userId, ex.getMessage());
            return 0L;
        }
    }

    public void bumpVersion(Long userId) {
        String key = CacheKeys.analyticsVersion(userId);
        try {
            redis.opsForValue().increment(key);
            redis.expire(key, properties.getCache().getAnalytics().getVersionTtl());
        } catch (DataAccessException ex) {
            log.warn("Could not bump analytics version for user {}: {}", userId, ex.getMessage());
        }
    }

    public <T> Optional<T> get(String key, Class<T> type) {
        try {
            String json = redis.opsForValue().get(key);
            if (json == null) {
                misses.increment();
                return Optional.empty();
            }
            T value = objectMapper.readValue(json, type);
            hits.increment();
            return Optional.of(value);
        } catch (JsonProcessingException ex) {
            log.warn("Corrupt analytics cache entry '{}', evicting it", key);
            misses.increment();
            evict(key);
            return Optional.empty();
        } catch (DataAccessException ex) {
            log.warn("Redis GET failed for analytics key '{}': {}", key, ex.getMessage());
            misses.increment();
            return Optional.empty();
        }
    }

    public void put(String key, Object value) {
        try {
            redis.opsForValue().set(key, objectMapper.writeValueAsString(value),
                    properties.getCache().getAnalytics().getTtl());
        } catch (JsonProcessingException ex) {
            log.warn("Could not serialise analytics value for '{}': {}", key, ex.getMessage());
        } catch (DataAccessException ex) {
            log.warn("Redis SET failed for analytics key '{}': {}", key, ex.getMessage());
        }
    }

    public void evict(String key) {
        try {
            redis.delete(key);
        } catch (DataAccessException ex) {
            log.warn("Redis DEL failed for analytics key '{}': {}", key, ex.getMessage());
        }
    }

    public long hitsTotal() {
        return hits.sum();
    }

    public long missesTotal() {
        return misses.sum();
    }

    public double hitRatio() {
        long hitCount = hits.sum();
        long total = hitCount + misses.sum();
        return total == 0 ? 0.0 : (double) hitCount / total;
    }
}
