package com.linkpulse.redirect;

import com.linkpulse.cache.CacheKeys;
import com.linkpulse.cache.CachedUrl;
import com.linkpulse.cache.RedirectCache;
import com.linkpulse.common.ShortCodePolicy;
import com.linkpulse.common.exception.LinkGoneException;
import com.linkpulse.common.exception.ResourceNotFoundException;
import com.linkpulse.config.AppProperties;
import com.linkpulse.url.repository.ShortUrlRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The hot path of LinkPulse: resolve {@code shortCode -> destination URL}.
 *
 * <p>Strategy: <b>cache-aside</b> with <b>negative caching</b>, <b>jittered TTL</b>, and
 * <b>stampede protection</b> (a short Redis lock + double-check + wait-for-population):
 *
 * <pre>
 * resolve(code)
 *   ├─ GET url:{code}  ── HIT  ──> validate active/expiry from the cached payload ──> redirect
 *   └─ MISS
 *        ├─ SET lock:url:{code} NX PX 3000
 *        │     ├─ acquired ──> double-check cache ──> SELECT ... WHERE short_code = ? ──> SET url:{code} ──> unlock
 *        │     └─ busy ──> poll cache briefly (the lock holder is loading) ──> fallback to PostgreSQL
 *        └─ Redis unavailable ──> go straight to PostgreSQL (cache is fail-open)
 * </pre>
 */
@Service
public class RedirectService {

    private static final Logger log = LoggerFactory.getLogger(RedirectService.class);

    private static final DefaultRedisScript<Long> RELEASE_LOCK_SCRIPT = new DefaultRedisScript<>(
            """
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final ShortUrlRepository shortUrlRepository;
    private final RedirectCache cache;
    private final RedirectCacheStats stats;
    private final StringRedisTemplate redis;
    private final AppProperties properties;

    public RedirectService(ShortUrlRepository shortUrlRepository,
                           RedirectCache cache,
                           RedirectCacheStats stats,
                           StringRedisTemplate redis,
                           AppProperties properties) {
        this.shortUrlRepository = shortUrlRepository;
        this.cache = cache;
        this.stats = stats;
        this.redis = redis;
        this.properties = properties;
    }

    public ResolvedLink resolve(String shortCode) {
        if (!ShortCodePolicy.isValidFormat(shortCode) || ShortCodePolicy.isReserved(shortCode)) {
            throw new ResourceNotFoundException("Short link not found");
        }

        CachedUrl cached;
        if (!cache.isEnabled()) {
            // Cache disabled (load-testing baseline): always read PostgreSQL.
            stats.recordMiss();
            cached = loadFromDatabase(shortCode);
        } else {
            cached = cache.get(shortCode).orElse(null);
            if (cached != null) {
                stats.recordHit();
            } else {
                stats.recordMiss();
                cached = loadWithStampedeProtection(shortCode);
            }
        }

        Instant now = Instant.now();
        if (!cached.found()) {
            throw new ResourceNotFoundException("Short link not found");
        }
        if (!cached.active()) {
            throw new LinkGoneException(LinkGoneException.Reason.INACTIVE);
        }
        if (cached.isExpiredAt(now)) {
            throw new LinkGoneException(LinkGoneException.Reason.EXPIRED);
        }
        return new ResolvedLink(cached.id(), cached.originalUrl());
    }

    /**
     * Cache miss path. Only one request per short code performs the database lookup while it holds
     * {@code lock:url:{code}}; concurrent requests for the same code wait for the populated entry.
     */
    private CachedUrl loadWithStampedeProtection(String shortCode) {
        String lockKey = CacheKeys.urlLock(shortCode);
        String lockToken = UUID.randomUUID().toString();

        LockOutcome outcome = tryAcquireLock(lockKey, lockToken);
        if (outcome == LockOutcome.UNAVAILABLE) {
            // Redis is down: the cache cannot help; serve from PostgreSQL directly.
            return loadFromDatabase(shortCode);
        }
        if (outcome == LockOutcome.ACQUIRED) {
            try {
                // Another request may have populated the cache between our GET and our SET NX.
                CachedUrl doubleChecked = cache.get(shortCode).orElse(null);
                if (doubleChecked != null) {
                    stats.recordHit();
                    return doubleChecked;
                }
                CachedUrl loaded = loadFromDatabase(shortCode);
                cache.put(shortCode, loaded);
                return loaded;
            } finally {
                releaseLock(lockKey, lockToken);
            }
        }

        // Lock is held by another request that is loading this code from PostgreSQL.
        stats.recordStampedeWait();
        AppProperties.RedirectCache cfg = properties.getCache().getRedirect();
        for (int attempt = 0; attempt < cfg.getLockWaitAttempts(); attempt++) {
            try {
                Thread.sleep(cfg.getLockWaitIntervalMs());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
            CachedUrl populated = cache.get(shortCode).orElse(null);
            if (populated != null) {
                return populated;
            }
        }

        // The lock holder did not publish in time (or failed). Fall back to PostgreSQL so the user still gets a redirect.
        stats.recordStampedeFallback();
        return loadFromDatabase(shortCode);
    }

    private LockOutcome tryAcquireLock(String lockKey, String lockToken) {
        try {
            Boolean acquired = redis.opsForValue().setIfAbsent(lockKey, lockToken, properties.getCache().getRedirect().getLockTtl());
            return Boolean.TRUE.equals(acquired) ? LockOutcome.ACQUIRED : LockOutcome.BUSY;
        } catch (DataAccessException ex) {
            stats.recordCacheError();
            log.warn("Redis unavailable while acquiring '{}': {}", lockKey, ex.getMessage());
            return LockOutcome.UNAVAILABLE;
        }
    }

    private void releaseLock(String lockKey, String lockToken) {
        try {
            redis.execute(RELEASE_LOCK_SCRIPT, List.of(lockKey), lockToken);
        } catch (DataAccessException ex) {
            stats.recordCacheError();
            log.warn("Failed to release lock '{}': {}", lockKey, ex.getMessage());
        }
    }

    private CachedUrl loadFromDatabase(String shortCode) {
        stats.recordDbLoad();
        return shortUrlRepository.findByShortCode(shortCode)
                .map(url -> CachedUrl.found(url.getId(), url.getOriginalUrl(), url.isActive(), url.getExpiresAt()))
                .orElseGet(CachedUrl::notFound);
    }

    private enum LockOutcome {
        ACQUIRED, BUSY, UNAVAILABLE
    }

    public record ResolvedLink(Long id, String originalUrl) {
    }
}
