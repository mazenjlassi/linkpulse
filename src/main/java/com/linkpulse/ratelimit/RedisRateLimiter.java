package com.linkpulse.ratelimit;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * Distributed token-bucket limiter backed by a single atomic Redis Lua script
 * ({@code scripts/token_bucket.lua}).
 * <p>
 * Fail-open policy: if Redis is unreachable the limiter allows the request and increments
 * {@link #failOpenCount()} — losing rate limiting is preferable to losing the ability to create links.
 */
@Component
public class RedisRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> TOKEN_BUCKET_SCRIPT = new DefaultRedisScript<>();

    static {
        TOKEN_BUCKET_SCRIPT.setLocation(new ClassPathResource("scripts/token_bucket.lua"));
        TOKEN_BUCKET_SCRIPT.setResultType(List.class);
    }

    private final StringRedisTemplate redis;
    private final LongAdder rejected = new LongAdder();
    private final LongAdder failOpen = new LongAdder();

    public RedisRateLimiter(StringRedisTemplate redis, MeterRegistry registry) {
        this.redis = redis;
        FunctionCounter.builder("linkpulse.rate.limit.rejected", this, RedisRateLimiter::rejectedCount)
                .description("Requests rejected by the rate limiter").register(registry);
        FunctionCounter.builder("linkpulse.rate.limit.fail.open", this, RedisRateLimiter::failOpenCount)
                .description("Requests allowed because Redis rate limiting was unavailable").register(registry);
    }

    /**
     * @param key             bucket key (one bucket per user + action)
     * @param capacity        burst size
     * @param refillPerMinute sustained refill rate
     * @param tokens          tokens to consume (usually 1)
     */
    public RateLimitDecision tryAcquire(String key, int capacity, double refillPerMinute, int tokens) {
        double refillPerSecond = refillPerMinute / 60.0;
        long ttlSeconds = (long) Math.ceil(capacity / Math.max(refillPerSecond, 0.001)) + 60;
        try {
            List<?> result = redis.execute(
                    TOKEN_BUCKET_SCRIPT,
                    List.of(key),
                    Integer.toString(capacity),
                    Double.toString(refillPerSecond),
                    Integer.toString(tokens),
                    Long.toString(ttlSeconds)
            );
            if (result == null || result.size() < 3) {
                failOpen.increment();
                log.warn("Rate limiter script returned an unexpected result for key '{}'", key);
                return RateLimitDecision.allow(capacity);
            }
            boolean allowed = asLong(result.get(0)) == 1L;
            long remaining = asLong(result.get(1));
            long retryAfter = asLong(result.get(2));
            if (!allowed) {
                rejected.increment();
            }
            return allowed
                    ? new RateLimitDecision(true, remaining, 0)
                    : new RateLimitDecision(false, remaining, Math.max(1, retryAfter));
        } catch (DataAccessException ex) {
            failOpen.increment();
            log.warn("Rate limiter unavailable, allowing request: {}", ex.getMessage());
            return RateLimitDecision.allow(capacity);
        }
    }

    public long rejectedCount() {
        return rejected.sum();
    }

    public long failOpenCount() {
        return failOpen.sum();
    }

    private static long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }
}
