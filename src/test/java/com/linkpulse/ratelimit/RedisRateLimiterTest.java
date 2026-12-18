package com.linkpulse.ratelimit;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisRateLimiterTest {

    @Mock
    private StringRedisTemplate redis;

    private RedisRateLimiter limiter() {
        return new RedisRateLimiter(redis, new SimpleMeterRegistry());
    }

    @SuppressWarnings("unchecked")
    @Test
    void allowsAndReportsRemainingTokensWhenScriptAccepts() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any()))
                .thenReturn(List.of(1L, 7L, 0L));
        RateLimitDecision decision = limiter().tryAcquire("rl:test:1", 20, 20.0, 1);

        assertThat(decision.allowed()).isTrue();
        assertThat(decision.remainingTokens()).isEqualTo(7L);
        assertThat(decision.retryAfterSeconds()).isZero();
    }

    @SuppressWarnings("unchecked")
    @Test
    void deniesWithRetryAfterAndCountsRejection() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any()))
                .thenReturn(List.of(0L, 0L, 3L));
        RedisRateLimiter limiter = limiter();
        RateLimitDecision decision = limiter.tryAcquire("rl:test:1", 20, 20.0, 1);

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.retryAfterSeconds()).isEqualTo(3L);
        assertThat(limiter.rejectedCount()).isEqualTo(1);
        assertThat(limiter.failOpenCount()).isZero();
    }

    @SuppressWarnings("unchecked")
    @Test
    void failsOpenWhenRedisIsUnavailable() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("redis down"));
        RedisRateLimiter limiter = limiter();
        RateLimitDecision decision = limiter.tryAcquire("rl:test:1", 20, 20.0, 1);

        assertThat(decision.allowed()).isTrue();
        assertThat(decision.remainingTokens()).isEqualTo(20);
        assertThat(limiter.failOpenCount()).isEqualTo(1);
        assertThat(limiter.rejectedCount()).isZero();
    }

    @SuppressWarnings("unchecked")
    @Test
    void failsOpenWhenScriptReturnsUnexpectedShape() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any()))
                .thenReturn(List.of(1L));
        RedisRateLimiter limiter = limiter();
        RateLimitDecision decision = limiter.tryAcquire("rl:test:1", 20, 20.0, 1);

        assertThat(decision.allowed()).isTrue();
        assertThat(limiter.failOpenCount()).isEqualTo(1);
    }
}
