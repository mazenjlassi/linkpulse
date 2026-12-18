package com.linkpulse.url.service;

import com.linkpulse.cache.AnalyticsCache;
import com.linkpulse.cache.RedirectCache;
import com.linkpulse.common.dto.PageResponse;
import com.linkpulse.common.exception.BadRequestException;
import com.linkpulse.common.exception.ConflictException;
import com.linkpulse.common.exception.RateLimitExceededException;
import com.linkpulse.common.exception.ResourceNotFoundException;
import com.linkpulse.config.AppProperties;
import com.linkpulse.ratelimit.RateLimitDecision;
import com.linkpulse.ratelimit.RedisRateLimiter;
import com.linkpulse.url.dto.CreateUrlRequest;
import com.linkpulse.url.dto.ShortUrlResponse;
import com.linkpulse.url.dto.UpdateUrlRequest;
import com.linkpulse.url.entity.ShortUrl;
import com.linkpulse.url.repository.ShortUrlRepository;
import com.linkpulse.user.Role;
import com.linkpulse.user.User;
import com.linkpulse.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UrlServiceTest {

    private static final long USER_ID = 1L;

    @Mock
    private ShortUrlRepository shortUrlRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ShortCodeGenerator codeGenerator;
    @Mock
    private RedirectCache redirectCache;
    @Mock
    private AnalyticsCache analyticsCache;
    @Mock
    private RedisRateLimiter rateLimiter;

    private UrlService urlService;
    private User owner;

    @BeforeEach
    void setUp() {
        AppProperties properties = new AppProperties();
        properties.setBaseUrl("https://lp.test/");
        urlService = new UrlService(shortUrlRepository, userRepository, codeGenerator,
                redirectCache, analyticsCache, rateLimiter, properties);
        owner = new User("owner@example.com", "hash", Role.USER);
        ReflectionTestUtils.setField(owner, "id", USER_ID);
    }

    private void allowRateLimit() {
        when(rateLimiter.tryAcquire("rl:url-create:1", 20, 20.0, 1)).thenReturn(RateLimitDecision.allow(19));
    }

    private ShortUrl existingLink(String code) {
        ShortUrl shortUrl = new ShortUrl(owner, "https://old.example.com", code, "Old", null);
        ReflectionTestUtils.setField(shortUrl, "id", 5L);
        return shortUrl;
    }

    @Test
    void createUrl_whenRateLimited_throws429WithoutTouchingDatabase() {
        when(rateLimiter.tryAcquire("rl:url-create:1", 20, 20.0, 1)).thenReturn(RateLimitDecision.deny(12));

        assertThatThrownBy(() -> urlService.createUrl(USER_ID,
                new CreateUrlRequest("https://example.com", null, null, null)))
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(ex -> assertThat(((RateLimitExceededException) ex).getRetryAfterSeconds()).isEqualTo(12));

        verifyNoInteractions(shortUrlRepository, userRepository);
    }

    @Test
    void createUrl_generatesCodeAndBuildsPublicShortUrl() {
        allowRateLimit();
        when(codeGenerator.generate()).thenReturn("aB3xY9");
        when(shortUrlRepository.existsByShortCode("aB3xY9")).thenReturn(false);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(owner));
        when(shortUrlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> {
            ShortUrl saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 10L);
            return saved;
        });

        ShortUrlResponse response = urlService.createUrl(USER_ID,
                new CreateUrlRequest("  https://example.com/articles/backend  ", null, "  Backend article ", null));

        assertThat(response.id()).isEqualTo(10L);
        assertThat(response.shortCode()).isEqualTo("aB3xY9");
        assertThat(response.shortUrl()).isEqualTo("https://lp.test/aB3xY9");
        assertThat(response.originalUrl()).isEqualTo("https://example.com/articles/backend");
        assertThat(response.title()).isEqualTo("Backend article");
        assertThat(response.active()).isTrue();
        assertThat(response.totalClicks()).isZero();
    }

    @Test
    void createUrl_retriesWhenGeneratedCodeAlreadyExists() {
        allowRateLimit();
        when(codeGenerator.generate()).thenReturn("aaaaaa", "bbbbbb");
        when(shortUrlRepository.existsByShortCode("aaaaaa")).thenReturn(true);
        when(shortUrlRepository.existsByShortCode("bbbbbb")).thenReturn(false);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(owner));
        when(shortUrlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ShortUrlResponse response = urlService.createUrl(USER_ID,
                new CreateUrlRequest("https://example.com", null, null, null));

        assertThat(response.shortCode()).isEqualTo("bbbbbb");
        verify(codeGenerator, org.mockito.Mockito.times(2)).generate();
    }

    @Test
    void createUrl_customAliasIsKeptAsProvided() {
        allowRateLimit();
        when(shortUrlRepository.existsByShortCode("my-Alias_1")).thenReturn(false);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(owner));
        when(shortUrlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ShortUrlResponse response = urlService.createUrl(USER_ID,
                new CreateUrlRequest("https://example.com", "my-Alias_1", null, null));

        assertThat(response.shortCode()).isEqualTo("my-Alias_1");
        verifyNoInteractions(codeGenerator);
    }

    @Test
    void createUrl_duplicateCustomAlias_throwsConflict() {
        allowRateLimit();
        when(shortUrlRepository.existsByShortCode("taken")).thenReturn(true);

        assertThatThrownBy(() -> urlService.createUrl(USER_ID,
                new CreateUrlRequest("https://example.com", "taken", null, null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already in use");

        verify(shortUrlRepository, never()).saveAndFlush(any());
    }

    @Test
    void createUrl_reservedAlias_throwsBadRequest() {
        allowRateLimit();

        assertThatThrownBy(() -> urlService.createUrl(USER_ID,
                new CreateUrlRequest("https://example.com", "API", null, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("reserved");

        verify(shortUrlRepository, never()).saveAndFlush(any());
    }

    @Test
    void createUrl_rejectsNonHttpDestination() {
        allowRateLimit();

        assertThatThrownBy(() -> urlService.createUrl(USER_ID,
                new CreateUrlRequest("javascript:alert(1)", null, null, null)))
                .isInstanceOf(BadRequestException.class);

        verify(shortUrlRepository, never()).saveAndFlush(any());
    }

    @Test
    void createUrl_rejectsExpiryInThePast() {
        allowRateLimit();

        assertThatThrownBy(() -> urlService.createUrl(USER_ID,
                new CreateUrlRequest("https://example.com", null, null, Instant.now().minusSeconds(60))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("future");

        verify(shortUrlRepository, never()).saveAndFlush(any());
    }

    @Test
    void updateUrl_linkOwnedByAnotherUser_isReportedAsNotFound() {
        when(shortUrlRepository.findByIdAndUserId(5L, USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> urlService.updateUrl(USER_ID, 5L,
                new UpdateUrlRequest("https://example.com/new", null, null, true)))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(redirectCache, analyticsCache);
    }

    @Test
    void updateUrl_evictsRedirectCacheAndBumpsAnalyticsVersion() {
        ShortUrl existing = existingLink("keep01");
        when(shortUrlRepository.findByIdAndUserId(5L, USER_ID)).thenReturn(Optional.of(existing));
        when(shortUrlRepository.saveAndFlush(existing)).thenReturn(existing);

        ShortUrlResponse response = urlService.updateUrl(USER_ID, 5L,
                new UpdateUrlRequest("https://new.example.com", "New", null, false));

        assertThat(response.originalUrl()).isEqualTo("https://new.example.com");
        assertThat(response.title()).isEqualTo("New");
        assertThat(response.active()).isFalse();
        verify(redirectCache).evict("keep01");
        verify(analyticsCache).bumpVersion(USER_ID);
    }

    @Test
    void deleteUrl_evictsRedirectCacheAndBumpsAnalyticsVersion() {
        ShortUrl existing = existingLink("gone02");
        when(shortUrlRepository.findByIdAndUserId(5L, USER_ID)).thenReturn(Optional.of(existing));

        urlService.deleteUrl(USER_ID, 5L);

        verify(shortUrlRepository).delete(existing);
        verify(redirectCache).evict("gone02");
        verify(analyticsCache).bumpVersion(USER_ID);
    }

    @Test
    void listUrls_clampsPageAndSizeAndSortsNewestFirst() {
        when(shortUrlRepository.findByUserId(eq(USER_ID), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 100), 0));

        PageResponse<ShortUrlResponse> response = urlService.listUrls(USER_ID, -5, 5000, null);

        assertThat(response.content()).isEmpty();
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(shortUrlRepository).findByUserId(eq(USER_ID), captor.capture());
        Pageable pageable = captor.getValue();
        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(UrlService.MAX_PAGE_SIZE);
        assertThat(pageable.getSort().getOrderFor("createdAt").getDirection().isDescending()).isTrue();
    }

    @Test
    void listUrls_withActiveFilterUsesFilteredQuery() {
        when(shortUrlRepository.findByUserIdAndActive(eq(USER_ID), eq(false), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        urlService.listUrls(USER_ID, 0, 20, false);

        verify(shortUrlRepository).findByUserIdAndActive(eq(USER_ID), eq(false), any(Pageable.class));
        verify(shortUrlRepository, never()).findByUserId(eq(USER_ID), any(Pageable.class));
    }
}
