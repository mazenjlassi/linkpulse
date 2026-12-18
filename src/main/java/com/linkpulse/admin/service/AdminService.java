package com.linkpulse.admin.service;

import com.linkpulse.admin.dto.AdminStatsResponse;
import com.linkpulse.admin.dto.AdminUrlResponse;
import com.linkpulse.admin.dto.AdminUserResponse;
import com.linkpulse.analytics.dto.TopLink;
import com.linkpulse.analytics.repository.DailyClickStatRepository;
import com.linkpulse.analytics.tracking.ClickMetrics;
import com.linkpulse.auth.RefreshTokenRepository;
import com.linkpulse.cache.AnalyticsCache;
import com.linkpulse.cache.RedirectCache;
import com.linkpulse.common.dto.PageResponse;
import com.linkpulse.common.exception.BadRequestException;
import com.linkpulse.common.exception.ResourceNotFoundException;
import com.linkpulse.common.util.TransactionHooks;
import com.linkpulse.config.AppProperties;
import com.linkpulse.ratelimit.RedisRateLimiter;
import com.linkpulse.redirect.RedirectCacheStats;
import com.linkpulse.url.entity.ShortUrl;
import com.linkpulse.url.repository.ShortUrlRepository;
import com.linkpulse.user.User;
import com.linkpulse.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Properties;

@Service
public class AdminService {

    private static final Logger log = LoggerFactory.getLogger(AdminService.class);
    private static final int MAX_PAGE_SIZE = 100;
    private static final int TOP_LINKS_LIMIT = 5;

    private final UserRepository userRepository;
    private final ShortUrlRepository shortUrlRepository;
    private final DailyClickStatRepository dailyClickStatRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RedirectCache redirectCache;
    private final RedirectCacheStats redirectCacheStats;
    private final AnalyticsCache analyticsCache;
    private final ClickMetrics clickMetrics;
    private final RedisRateLimiter rateLimiter;
    private final StringRedisTemplate redis;
    private final AppProperties properties;

    public AdminService(UserRepository userRepository,
                        ShortUrlRepository shortUrlRepository,
                        DailyClickStatRepository dailyClickStatRepository,
                        RefreshTokenRepository refreshTokenRepository,
                        RedirectCache redirectCache,
                        RedirectCacheStats redirectCacheStats,
                        AnalyticsCache analyticsCache,
                        ClickMetrics clickMetrics,
                        RedisRateLimiter rateLimiter,
                        StringRedisTemplate redis,
                        AppProperties properties) {
        this.userRepository = userRepository;
        this.shortUrlRepository = shortUrlRepository;
        this.dailyClickStatRepository = dailyClickStatRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.redirectCache = redirectCache;
        this.redirectCacheStats = redirectCacheStats;
        this.analyticsCache = analyticsCache;
        this.clickMetrics = clickMetrics;
        this.rateLimiter = rateLimiter;
        this.redis = redis;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminUserResponse> listUsers(int page, int size) {
        Pageable pageable = PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );
        return PageResponse.from(userRepository.findAll(pageable), AdminUserResponse::from);
    }

    /**
     * Enables/disables a user. Disabling immediately blocks API access (the JWT filter checks the enabled flag
     * on every request) and revokes all of the user's refresh tokens.
     */
    @Transactional
    public AdminUserResponse setUserEnabled(Long actingAdminId, Long userId, boolean enabled) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (user.getId().equals(actingAdminId) && !enabled) {
            throw new BadRequestException("You cannot disable your own account");
        }
        if (user.isEnabled() == enabled) {
            return AdminUserResponse.from(user);
        }
        user.setEnabled(enabled);
        if (!enabled) {
            refreshTokenRepository.revokeAllActiveByUserId(userId);
        }
        User saved = userRepository.saveAndFlush(user);
        log.info("Admin id={} set enabled={} for user id={}", actingAdminId, enabled, userId);
        return AdminUserResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminUrlResponse> listUrls(int page, int size) {
        Pageable pageable = PageRequest.of(
                Math.max(page, 0),
                Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );
        return PageResponse.from(shortUrlRepository.findAllWithUser(pageable), AdminUrlResponse::from);
    }

    /**
     * Enables/disables any link (e.g. an abusive link). After commit the redirect cache entry is evicted and the
     * owner's analytics cache version is bumped, so the change is visible on the very next request.
     */
    @Transactional
    public AdminUrlResponse setLinkActive(Long adminId, Long linkId, boolean active) {
        ShortUrl link = shortUrlRepository.findWithUserById(linkId)
                .orElseThrow(() -> new ResourceNotFoundException("Short link not found"));
        if (link.isActive() == active) {
            return AdminUrlResponse.from(link);
        }
        link.update(link.getOriginalUrl(), link.getTitle(), link.getExpiresAt(), active);
        ShortUrl saved = shortUrlRepository.saveAndFlush(link);

        String shortCode = saved.getShortCode();
        Long ownerId = saved.getUser().getId();
        TransactionHooks.afterCommit(() -> {
            redirectCache.evict(shortCode);
            analyticsCache.bumpVersion(ownerId);
        });
        log.info("Admin id={} set active={} for link id={} (code {})", adminId, active, linkId, shortCode);
        return AdminUrlResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public AdminStatsResponse getStats() {
        long totalUsers = userRepository.count();
        long enabledUsers = userRepository.countByEnabledTrue();
        long totalLinks = shortUrlRepository.count();
        long activeLinks = shortUrlRepository.countByActiveTrue();
        long totalClicks = shortUrlRepository.sumTotalClicks();
        long clicksToday = dailyClickStatRepository.sumClicksByDay(LocalDate.now(ZoneOffset.UTC));

        AdminStatsResponse.RedirectCacheInfo redirectInfo = new AdminStatsResponse.RedirectCacheInfo(
                redirectCache.isEnabled(),
                redirectCacheStats.hitsTotal(),
                redirectCacheStats.missesTotal(),
                round4(redirectCacheStats.hitRatio()),
                redirectCacheStats.dbLoadsTotal(),
                redirectCacheStats.stampedeWaitsTotal(),
                redirectCacheStats.stampedeFallbacksTotal(),
                redirectCacheStats.cacheErrorsTotal()
        );
        AdminStatsResponse.AnalyticsCacheInfo analyticsInfo = new AdminStatsResponse.AnalyticsCacheInfo(
                analyticsCache.hitsTotal(),
                analyticsCache.missesTotal(),
                round4(analyticsCache.hitRatio())
        );
        AdminStatsResponse.ClickPipelineInfo pipelineInfo = new AdminStatsResponse.ClickPipelineInfo(
                properties.getAnalytics().getAsync().isEnabled(),
                clickMetrics.recordedTotal(),
                clickMetrics.droppedTotal(),
                clickMetrics.failedTotal()
        );
        AdminStatsResponse.RateLimitInfo rateLimitInfo = new AdminStatsResponse.RateLimitInfo(
                rateLimiter.rejectedCount(),
                rateLimiter.failOpenCount()
        );

        List<TopLink> topLinks = shortUrlRepository.findTopLinksAllTime(PageRequest.of(0, TOP_LINKS_LIMIT))
                .stream()
                .map(row -> new TopLink(row.getId(), row.getShortCode(), row.getOriginalUrl(),
                        row.getClicks() == null ? 0L : row.getClicks()))
                .toList();

        return new AdminStatsResponse(
                totalUsers,
                enabledUsers,
                totalLinks,
                activeLinks,
                totalClicks,
                clicksToday,
                redirectInfo,
                analyticsInfo,
                pipelineInfo,
                rateLimitInfo,
                readRedisInfo(),
                topLinks
        );
    }

    /** Best-effort Redis INFO for the admin dashboard; never fails the stats endpoint. */
    private AdminStatsResponse.RedisInfo readRedisInfo() {
        try {
            Properties memory = redis.execute((RedisCallback<Properties>) connection -> connection.serverCommands().info("memory"));
            Properties clients = redis.execute((RedisCallback<Properties>) connection -> connection.serverCommands().info("clients"));
            Properties server = redis.execute((RedisCallback<Properties>) connection -> connection.serverCommands().info("server"));
            String usedMemory = memory == null ? null : memory.getProperty("used_memory_human");
            Long connectedClients = parseLong(clients == null ? null : clients.getProperty("connected_clients"));
            Long uptimeSeconds = parseLong(server == null ? null : server.getProperty("uptime_in_seconds"));
            return new AdminStatsResponse.RedisInfo(usedMemory, connectedClients, uptimeSeconds);
        } catch (RuntimeException ex) {
            log.warn("Could not read Redis INFO: {}", ex.getMessage());
            return new AdminStatsResponse.RedisInfo(null, null, null);
        }
    }

    private static Long parseLong(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }
}
