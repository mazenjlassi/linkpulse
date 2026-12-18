package com.linkpulse.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.linkpulse.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedirectCacheTest {

    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private RedirectCache cache;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        AppProperties properties = new AppProperties();
        cache = new RedirectCache(redis, mapper, properties);
    }

    private Duration captureTtl(CachedUrl value) {
        when(redis.opsForValue()).thenReturn(valueOperations);
        cache.put("code01", value);
        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(eq("url:code01"), any(String.class), ttl.capture());
        return ttl.getValue();
    }

    @Test
    void activeEntryTtlIsBasePlusOrMinusJitter() {
        Duration ttl = captureTtl(CachedUrl.found(1L, "https://example.com", true, null));
        assertThat(ttl).isBetween(Duration.ofMinutes(25), Duration.ofMinutes(35));
    }

    @Test
    void negativeEntryUsesShortTtl() {
        assertThat(captureTtl(CachedUrl.notFound())).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void inactiveEntryUsesInactiveTtl() {
        assertThat(captureTtl(CachedUrl.found(1L, "https://example.com", false, null)))
                .isEqualTo(Duration.ofMinutes(2));
    }

    @Test
    void ttlIsCappedByLinkExpiry() {
        Duration ttl = captureTtl(CachedUrl.found(1L, "https://example.com", true, Instant.now().plusSeconds(90)));
        assertThat(ttl).isBetween(Duration.ofSeconds(1), Duration.ofSeconds(90));
    }

    @Test
    void alreadyExpiredEntryGetsInactiveTtl() {
        Duration ttl = captureTtl(CachedUrl.found(1L, "https://example.com", true, Instant.now().minusSeconds(5)));
        assertThat(ttl).isEqualTo(Duration.ofMinutes(2));
    }

    @Test
    void putDoesNothingWhenCacheIsDisabled() {
        AppProperties properties = new AppProperties();
        properties.getCache().getRedirect().setEnabled(false);
        RedirectCache disabled = new RedirectCache(redis, new ObjectMapper(), properties);
        disabled.put("code01", CachedUrl.found(1L, "https://example.com", true, null));
        verify(redis, org.mockito.Mockito.never()).opsForValue();
    }
}
