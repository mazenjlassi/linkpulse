package com.linkpulse.url.service;

import com.linkpulse.cache.AnalyticsCache;
import com.linkpulse.cache.RedirectCache;
import com.linkpulse.common.ShortCodePolicy;
import com.linkpulse.common.dto.PageResponse;
import com.linkpulse.common.exception.BadRequestException;
import com.linkpulse.common.exception.ConflictException;
import com.linkpulse.common.exception.RateLimitExceededException;
import com.linkpulse.common.exception.ResourceNotFoundException;
import com.linkpulse.common.util.TransactionHooks;
import com.linkpulse.common.util.UrlValidator;
import com.linkpulse.config.AppProperties;
import com.linkpulse.ratelimit.RateLimitDecision;
import com.linkpulse.ratelimit.RedisRateLimiter;
import com.linkpulse.url.dto.CreateUrlRequest;
import com.linkpulse.url.dto.ShortUrlResponse;
import com.linkpulse.url.dto.UpdateUrlRequest;
import com.linkpulse.url.entity.ShortUrl;
import com.linkpulse.url.repository.ShortUrlRepository;
import com.linkpulse.user.User;
import com.linkpulse.user.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class UrlService {

    public static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_CODE_GENERATION_ATTEMPTS = 5;

    private final ShortUrlRepository shortUrlRepository;
    private final UserRepository userRepository;
    private final ShortCodeGenerator codeGenerator;
    private final RedirectCache redirectCache;
    private final AnalyticsCache analyticsCache;
    private final RedisRateLimiter rateLimiter;
    private final AppProperties properties;
    private final String baseUrl;

    public UrlService(ShortUrlRepository shortUrlRepository,
                      UserRepository userRepository,
                      ShortCodeGenerator codeGenerator,
                      RedirectCache redirectCache,
                      AnalyticsCache analyticsCache,
                      RedisRateLimiter rateLimiter,
                      AppProperties properties) {
        this.shortUrlRepository = shortUrlRepository;
        this.userRepository = userRepository;
        this.codeGenerator = codeGenerator;
        this.redirectCache = redirectCache;
        this.analyticsCache = analyticsCache;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.baseUrl = stripTrailingSlash(properties.getBaseUrl());
    }

    @Transactional
    public ShortUrlResponse createUrl(Long userId, CreateUrlRequest request) {
        enforceCreateRateLimit(userId);

        String originalUrl = UrlValidator.validateAndNormalize(request.originalUrl());
        Instant expiresAt = request.expiresAt();
        if (expiresAt != null && !expiresAt.isAfter(Instant.now())) {
            throw new BadRequestException("expiresAt must be in the future");
        }

        String shortCode;
        if (request.customAlias() != null) {
            shortCode = request.customAlias();
            if (!ShortCodePolicy.isValidFormat(shortCode)) {
                throw new BadRequestException("Alias must be 3-32 characters using letters, digits, '_' or '-'");
            }
            if (ShortCodePolicy.isReserved(shortCode)) {
                throw new BadRequestException("Alias '" + shortCode + "' is reserved");
            }
            if (shortUrlRepository.existsByShortCode(shortCode)) {
                throw new ConflictException("Alias '" + shortCode + "' is already in use");
            }
        } else {
            shortCode = generateUniqueCode();
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        ShortUrl shortUrl = new ShortUrl(user, originalUrl, shortCode, trimToNull(request.title()), expiresAt);
        // flush so a racing duplicate alias fails here as DataIntegrityViolationException -> 409.
        ShortUrl saved = shortUrlRepository.saveAndFlush(shortUrl);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<ShortUrlResponse> listUrls(Long userId, int page, int size, Boolean active) {
        Pageable pageable = PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );
        Page<ShortUrl> result = active == null
                ? shortUrlRepository.findByUserId(userId, pageable)
                : shortUrlRepository.findByUserIdAndActive(userId, active, pageable);
        return PageResponse.from(result, this::toResponse);
    }

    @Transactional(readOnly = true)
    public ShortUrlResponse getUrl(Long userId, Long id) {
        return toResponse(findOwned(userId, id));
    }

    @Transactional
    public ShortUrlResponse updateUrl(Long userId, Long id, UpdateUrlRequest request) {
        ShortUrl shortUrl = findOwned(userId, id);

        String originalUrl = UrlValidator.validateAndNormalize(request.originalUrl());
        Instant expiresAt = request.expiresAt();
        if (expiresAt != null && !expiresAt.isAfter(Instant.now())) {
            throw new BadRequestException("expiresAt must be in the future");
        }

        shortUrl.update(originalUrl, trimToNull(request.title()), expiresAt, Boolean.TRUE.equals(request.active()));
        ShortUrl saved = shortUrlRepository.saveAndFlush(shortUrl);

        // Cache-aside requires explicit invalidation: the redirect cache may still hold the old destination
        // (or the old active/expiry flags). Bump the analytics version too because responses embed URL fields.
        String shortCode = saved.getShortCode();
        TransactionHooks.afterCommit(() -> {
            redirectCache.evict(shortCode);
            analyticsCache.bumpVersion(userId);
        });
        return toResponse(saved);
    }

    @Transactional
    public void deleteUrl(Long userId, Long id) {
        ShortUrl shortUrl = findOwned(userId, id);
        String shortCode = shortUrl.getShortCode();
        shortUrlRepository.delete(shortUrl);
        TransactionHooks.afterCommit(() -> {
            redirectCache.evict(shortCode);
            analyticsCache.bumpVersion(userId);
        });
    }

    private ShortUrl findOwned(Long userId, Long id) {
        // Deliberately 404 (not 403) for links owned by someone else: do not leak which ids exist.
        return shortUrlRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Short link not found"));
    }

    private String generateUniqueCode() {
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            String code = codeGenerator.generate();
            if (!ShortCodePolicy.isReserved(code) && !shortUrlRepository.existsByShortCode(code)) {
                return code;
            }
        }
        throw new IllegalStateException("Could not generate a unique short code after "
                + MAX_CODE_GENERATION_ATTEMPTS + " attempts");
    }

    private void enforceCreateRateLimit(Long userId) {
        AppProperties.UrlCreate cfg = properties.getRateLimit().getUrlCreate();
        if (!cfg.isEnabled()) {
            return;
        }
        RateLimitDecision decision = rateLimiter.tryAcquire(
                com.linkpulse.cache.CacheKeys.urlCreateRateLimit(userId),
                cfg.getCapacity(),
                cfg.getRefillPerMinute(),
                1
        );
        if (!decision.allowed()) {
            throw new RateLimitExceededException(decision.retryAfterSeconds());
        }
    }

    private ShortUrlResponse toResponse(ShortUrl url) {
        return ShortUrlResponse.from(url, baseUrl);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String stripTrailingSlash(String value) {
        return value == null ? "" : value.replaceAll("/+$", "");
    }
}
