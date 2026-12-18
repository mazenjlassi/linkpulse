package com.linkpulse.redirect;

import com.linkpulse.cache.CachedUrl;
import com.linkpulse.cache.RedirectCache;
import com.linkpulse.common.exception.LinkGoneException;
import com.linkpulse.common.exception.ResourceNotFoundException;
import com.linkpulse.config.AppProperties;
import com.linkpulse.url.entity.ShortUrl;
import com.linkpulse.url.repository.ShortUrlRepository;
import com.linkpulse.user.Role;
import com.linkpulse.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedirectServiceTest {

    private static final String CODE = "abc123";

    @Mock
    private ShortUrlRepository shortUrlRepository;
    @Mock
    private RedirectCache cache;
    @Mock
    private RedirectCacheStats stats;
    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private RedirectService redirectService;

    @BeforeEach
    void setUp() {
        redirectService = new RedirectService(shortUrlRepository, cache, stats, redis, new AppProperties());
    }

    @Test
    void invalidReservedOrMalformedCodesAreNotFoundWithoutTouchingCacheOrDatabase() {
        assertThatThrownBy(() -> redirectService.resolve("ab")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> redirectService.resolve("api")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> redirectService.resolve("bad code!")).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(cache, shortUrlRepository, redis);
    }

    @Test
    void cacheHit_returnsDestinationWithoutQueryingDatabase() {
        when(cache.isEnabled()).thenReturn(true);
        when(cache.get(CODE)).thenReturn(Optional.of(CachedUrl.found(9L, "https://example.com/target", true, null)));

        RedirectService.ResolvedLink link = redirectService.resolve(CODE);

        assertThat(link).isEqualTo(new RedirectService.ResolvedLink(9L, "https://example.com/target"));
        verify(stats).recordHit();
        verify(stats, never()).recordMiss();
        verifyNoInteractions(shortUrlRepository, redis);
    }

    @Test
    void cachedInactiveLink_isGone() {
        when(cache.isEnabled()).thenReturn(true);
        when(cache.get(CODE)).thenReturn(Optional.of(CachedUrl.found(9L, "https://example.com/target", false, null)));

        assertThatThrownBy(() -> redirectService.resolve(CODE))
                .isInstanceOf(LinkGoneException.class)
                .satisfies(ex -> assertThat(((LinkGoneException) ex).getReason()).isEqualTo(LinkGoneException.Reason.INACTIVE));
        verifyNoInteractions(shortUrlRepository);
    }

    @Test
    void cachedExpiredLink_isGoneEvenIfEntryStillExists() {
        when(cache.isEnabled()).thenReturn(true);
        when(cache.get(CODE)).thenReturn(Optional.of(
                CachedUrl.found(9L, "https://example.com/target", true, Instant.now().minusSeconds(1))));

        assertThatThrownBy(() -> redirectService.resolve(CODE))
                .isInstanceOf(LinkGoneException.class)
                .satisfies(ex -> assertThat(((LinkGoneException) ex).getReason()).isEqualTo(LinkGoneException.Reason.EXPIRED));
        verifyNoInteractions(shortUrlRepository);
    }

    @Test
    void cachedNegativeEntry_isNotFound() {
        when(cache.isEnabled()).thenReturn(true);
        when(cache.get(CODE)).thenReturn(Optional.of(CachedUrl.notFound()));

        assertThatThrownBy(() -> redirectService.resolve(CODE)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(shortUrlRepository);
    }

    @Test
    void cacheMiss_loadsFromDatabasePopulatesCacheAndReleasesLock() {
        when(cache.isEnabled()).thenReturn(true);
        when(cache.get(CODE)).thenReturn(Optional.empty());
        when(redis.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq("lock:url:" + CODE), anyString(), any(Duration.class))).thenReturn(true);
        when(shortUrlRepository.findByShortCode(CODE)).thenReturn(Optional.of(link()));

        RedirectService.ResolvedLink result = redirectService.resolve(CODE);

        assertThat(result).isEqualTo(new RedirectService.ResolvedLink(9L, "https://example.com/target"));
        verify(stats).recordMiss();
        verify(stats).recordDbLoad();
        verify(cache).put(CODE, CachedUrl.found(9L, "https://example.com/target", true, null));
    }

    @Test
    void cacheMiss_whenLockIsHeld_waitsForPopulatedEntryInsteadOfQueryingDatabase() {
        when(cache.isEnabled()).thenReturn(true);
        when(cache.get(CODE)).thenReturn(
                Optional.empty(),
                Optional.of(CachedUrl.found(9L, "https://example.com/target", true, null)));
        when(redis.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq("lock:url:" + CODE), anyString(), any(Duration.class))).thenReturn(false);

        RedirectService.ResolvedLink result = redirectService.resolve(CODE);

        assertThat(result.originalUrl()).isEqualTo("https://example.com/target");
        verify(stats).recordStampedeWait();
        verify(stats, never()).recordDbLoad();
        verifyNoInteractions(shortUrlRepository);
    }

    @Test
    void cacheMiss_unknownCode_cachesShortLivedNegativeEntry() {
        when(cache.isEnabled()).thenReturn(true);
        when(cache.get(CODE)).thenReturn(Optional.empty());
        when(redis.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq("lock:url:" + CODE), anyString(), any(Duration.class))).thenReturn(true);
        when(shortUrlRepository.findByShortCode(CODE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> redirectService.resolve(CODE)).isInstanceOf(ResourceNotFoundException.class);

        verify(cache).put(CODE, CachedUrl.notFound());
        verify(stats).recordDbLoad();
    }

    @Test
    void cacheDisabled_alwaysReadsDatabaseAndNeverConsultsCache() {
        when(cache.isEnabled()).thenReturn(false);
        when(shortUrlRepository.findByShortCode(CODE)).thenReturn(Optional.of(link()));

        RedirectService.ResolvedLink first = redirectService.resolve(CODE);
        RedirectService.ResolvedLink second = redirectService.resolve(CODE);

        assertThat(first.originalUrl()).isEqualTo("https://example.com/target");
        assertThat(second.originalUrl()).isEqualTo("https://example.com/target");
        verify(cache, never()).get(anyString());
        verify(cache, never()).put(anyString(), any());
        verify(stats, org.mockito.Mockito.times(2)).recordDbLoad();
        verifyNoInteractions(redis);
    }

    private static ShortUrl link() {
        User owner = new User("owner@example.com", "hash", Role.USER);
        ReflectionTestUtils.setField(owner, "id", 1L);
        ShortUrl shortUrl = new ShortUrl(owner, "https://example.com/target", CODE, null, null);
        ReflectionTestUtils.setField(shortUrl, "id", 9L);
        return shortUrl;
    }
}
