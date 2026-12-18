package com.linkpulse.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.linkpulse.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Low-level Redis storage for the redirect cache ({@code url:{shortCode}} -> JSON {@link CachedUrl}).
 * <p>
 * Redis is treated strictly as an optimisation: every Redis failure is logged and surfaced as a cache miss
 * so redirects keep working from PostgreSQL if Redis is unavailable ("fail-open" caching).
 */
@Component
public class RedirectCache {

    private static final Logger log = LoggerFactory.getLogger(RedirectCache.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final AppProperties properties;

    public RedirectCache(StringRedisTemplate redis, ObjectMapper objectMapper, AppProperties properties) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public boolean isEnabled() {
        return properties.getCache().getRedirect().isEnabled();
    }

    public Optional<CachedUrl> get(String shortCode) {
        String key = CacheKeys.url(shortCode);
        try {
            String json = redis.opsForValue().get(key);
            if (json == null) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json, CachedUrl.class));
        } catch (JsonProcessingException ex) {
            log.warn("Corrupt redirect cache entry for code '{}', evicting it", shortCode);
            evict(shortCode);
            return Optional.empty();
        } catch (DataAccessException ex) {
            log.warn("Redis GET failed for code '{}': {}", shortCode, ex.getMessage());
            return Optional.empty();
        }
    }

    public void put(String shortCode, CachedUrl value) {
        if (!isEnabled()) {
            return;
        }
        Duration ttl = ttlFor(value);
        try {
            redis.opsForValue().set(CacheKeys.url(shortCode), objectMapper.writeValueAsString(value), ttl);
        } catch (JsonProcessingException ex) {
            log.warn("Could not serialise cache entry for code '{}': {}", shortCode, ex.getMessage());
        } catch (DataAccessException ex) {
            log.warn("Redis SET failed for code '{}': {}", shortCode, ex.getMessage());
        }
    }

    public void evict(String shortCode) {
        try {
            redis.delete(CacheKeys.url(shortCode));
        } catch (DataAccessException ex) {
            log.warn("Redis DEL failed for code '{}': {}", shortCode, ex.getMessage());
        }
    }

    /**
     * Computes the entry TTL:
     * <ul>
     *   <li>negative entries: short {@code negative-ttl};</li>
     *   <li>inactive entries: {@code inactive-ttl} (tombstone, still evicted eagerly on re-enable);</li>
     *   <li>active entries: base TTL ± random jitter, capped so a cached entry never outlives the link's expiry.</li>
     * </ul>
     * Jitter spreads expirations of hot keys so they do not all expire at the same instant.
     */
    Duration ttlFor(CachedUrl value) {
        AppProperties.RedirectCache cfg = properties.getCache().getRedirect();
        if (!value.found()) {
            return cfg.getNegativeTtl();
        }
        if (!value.active()) {
            return cfg.getInactiveTtl();
        }
        long jitterMillis = cfg.getJitter().toMillis();
        long ttlMillis = cfg.getTtl().toMillis();
        if (jitterMillis > 0) {
            ttlMillis += ThreadLocalRandom.current().nextLong(-jitterMillis, jitterMillis + 1);
        }
        ttlMillis = Math.max(1000L, ttlMillis);
        if (value.expiresAt() != null) {
            long untilExpiry = Duration.between(Instant.now(), value.expiresAt()).toMillis();
            if (untilExpiry <= 0) {
                return cfg.getInactiveTtl();
            }
            ttlMillis = Math.min(ttlMillis, untilExpiry);
        }
        return Duration.ofMillis(ttlMillis);
    }
}
