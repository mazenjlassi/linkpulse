package com.linkpulse.analytics.service;

import com.linkpulse.analytics.dto.BreakdownItem;
import com.linkpulse.analytics.dto.DailyClicks;
import com.linkpulse.analytics.dto.DashboardResponse;
import com.linkpulse.analytics.dto.HourlyClicks;
import com.linkpulse.analytics.dto.LinkAnalyticsResponse;
import com.linkpulse.analytics.dto.RecentClick;
import com.linkpulse.analytics.dto.TopLink;
import com.linkpulse.analytics.entity.DailyClickStat;
import com.linkpulse.analytics.repository.ClickEventRepository;
import com.linkpulse.analytics.repository.DailyClickStatRepository;
import com.linkpulse.analytics.repository.HourCountProjection;
import com.linkpulse.analytics.repository.NameCountProjection;
import com.linkpulse.analytics.repository.RecentClickProjection;
import com.linkpulse.analytics.repository.TopLinkProjection;
import com.linkpulse.cache.AnalyticsCache;
import com.linkpulse.cache.CacheKeys;
import com.linkpulse.common.exception.BadRequestException;
import com.linkpulse.common.exception.ResourceNotFoundException;
import com.linkpulse.url.entity.ShortUrl;
import com.linkpulse.url.repository.ShortUrlRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Read side of analytics. Expensive aggregation responses are cached in Redis using
 * cache-aside + per-user versioned keys (see {@link AnalyticsCache}).
 */
@Service
public class AnalyticsService {

    public static final int DEFAULT_RANGE_DAYS = 30;
    public static final int MAX_RANGE_DAYS = 366;
    static final int RECENT_CLICKS_LIMIT = 10;
    static final int TOP_LINKS_LIMIT = 5;

    private final ShortUrlRepository shortUrlRepository;
    private final DailyClickStatRepository dailyClickStatRepository;
    private final ClickEventRepository clickEventRepository;
    private final AnalyticsCache analyticsCache;

    public AnalyticsService(ShortUrlRepository shortUrlRepository,
                            DailyClickStatRepository dailyClickStatRepository,
                            ClickEventRepository clickEventRepository,
                            AnalyticsCache analyticsCache) {
        this.shortUrlRepository = shortUrlRepository;
        this.dailyClickStatRepository = dailyClickStatRepository;
        this.clickEventRepository = clickEventRepository;
        this.analyticsCache = analyticsCache;
    }

    /**
     * Link analytics for the owner, or for any link when called by an administrator.
     * A link owned by somebody else is reported as 404 so ids cannot be enumerated.
     */
    @Transactional(readOnly = true)
    public LinkAnalyticsResponse getLinkAnalytics(Long requesterId, boolean admin, Long linkId,
                                                  LocalDate from, LocalDate to) {
        DateRange range = DateRange.resolve(from, to);
        ShortUrl link = (admin
                ? shortUrlRepository.findById(linkId)
                : shortUrlRepository.findByIdAndUserId(linkId, requesterId))
                .orElseThrow(() -> new ResourceNotFoundException("Short link not found"));

        Long ownerId = link.getUser().getId();
        long version = analyticsCache.currentVersion(ownerId);
        String cacheKey = CacheKeys.analyticsLink(linkId, version, range.from(), range.to());

        Optional<LinkAnalyticsResponse> cached = analyticsCache.get(cacheKey, LinkAnalyticsResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        LinkAnalyticsResponse computed = computeLinkAnalytics(link, range);
        analyticsCache.put(cacheKey, computed);
        return computed;
    }

    @Transactional(readOnly = true)
    public DashboardResponse getDashboard(Long userId, LocalDate from, LocalDate to) {
        DateRange range = DateRange.resolve(from, to);
        long version = analyticsCache.currentVersion(userId);
        String cacheKey = CacheKeys.analyticsDashboard(userId, version, range.from(), range.to());

        Optional<DashboardResponse> cached = analyticsCache.get(cacheKey, DashboardResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }
        DashboardResponse computed = computeDashboard(userId, range);
        analyticsCache.put(cacheKey, computed);
        return computed;
    }

    private LinkAnalyticsResponse computeLinkAnalytics(ShortUrl link, DateRange range) {
        Long linkId = link.getId();

        // Daily series + period total come from the pre-aggregated rollup table (no scan of click_events).
        Map<LocalDate, Long> clicksByDay = new HashMap<>();
        for (DailyClickStat row : dailyClickStatRepository
                .findByShortUrlIdAndDayBetweenOrderByDayAsc(linkId, range.from(), range.to())) {
            clicksByDay.put(row.getDay(), row.getClicks());
        }
        List<DailyClicks> clicksPerDay = fillDays(range, clicksByDay);
        long clicksInPeriod = clicksPerDay.stream().mapToLong(DailyClicks::clicks).sum();

        Instant fromInclusive = range.fromInclusive();
        Instant toExclusive = range.toExclusive();

        List<HourlyClicks> clicksPerHour = fillHours(
                clickEventRepository.countByHourOfDay(linkId, fromInclusive, toExclusive));
        List<BreakdownItem> byDevice = toBreakdown(
                clickEventRepository.countByDeviceType(linkId, fromInclusive, toExclusive));
        List<BreakdownItem> byBrowser = toBreakdown(
                clickEventRepository.countByBrowser(linkId, fromInclusive, toExclusive));
        List<BreakdownItem> byOs = toBreakdown(
                clickEventRepository.countByOperatingSystem(linkId, fromInclusive, toExclusive));
        List<BreakdownItem> byReferrer = toBreakdown(
                clickEventRepository.countByReferrer(linkId, fromInclusive, toExclusive));
        List<RecentClick> recentClicks = toRecent(
                clickEventRepository.findRecentByShortUrlId(linkId, PageRequest.of(0, RECENT_CLICKS_LIMIT)));

        return new LinkAnalyticsResponse(
                linkId,
                link.getShortCode(),
                link.getOriginalUrl(),
                link.getTotalClicks(),
                range.from(),
                range.to(),
                clicksInPeriod,
                averagePerDay(clicksInPeriod, range.days()),
                clicksPerDay,
                clicksPerHour,
                byDevice,
                byBrowser,
                byOs,
                byReferrer,
                recentClicks
        );
    }

    private DashboardResponse computeDashboard(Long userId, DateRange range) {
        long totalLinks = shortUrlRepository.countByUserId(userId);
        long activeLinks = shortUrlRepository.countByUserIdAndActiveTrue(userId);
        long totalClicks = shortUrlRepository.sumTotalClicksByUserId(userId);

        Map<LocalDate, Long> clicksByDay = new HashMap<>();
        for (var row : dailyClickStatRepository.sumDailyClicksForUser(userId, range.from(), range.to())) {
            clicksByDay.put(row.getDay(), row.getClicks() == null ? 0L : row.getClicks());
        }
        List<DailyClicks> clicksPerDay = fillDays(range, clicksByDay);
        long clicksInPeriod = clicksPerDay.stream().mapToLong(DailyClicks::clicks).sum();

        List<TopLink> topLinks = dailyClickStatRepository
                .findTopLinksForUser(userId, range.from(), range.to(), PageRequest.of(0, TOP_LINKS_LIMIT))
                .stream()
                .map(AnalyticsService::toTopLink)
                .toList();

        List<RecentClick> recentClicks = toRecent(
                clickEventRepository.findRecentByUserId(userId, PageRequest.of(0, RECENT_CLICKS_LIMIT)));

        return new DashboardResponse(
                totalLinks,
                activeLinks,
                totalClicks,
                range.from(),
                range.to(),
                clicksInPeriod,
                averagePerDay(clicksInPeriod, range.days()),
                clicksPerDay,
                topLinks,
                recentClicks
        );
    }

    private static List<DailyClicks> fillDays(DateRange range, Map<LocalDate, Long> clicksByDay) {
        List<DailyClicks> series = new ArrayList<>(range.days());
        for (LocalDate day = range.from(); !day.isAfter(range.to()); day = day.plusDays(1)) {
            series.add(new DailyClicks(day, clicksByDay.getOrDefault(day, 0L)));
        }
        return series;
    }

    private static List<HourlyClicks> fillHours(List<HourCountProjection> rows) {
        Map<Integer, Long> clicksByHour = new HashMap<>();
        for (HourCountProjection row : rows) {
            clicksByHour.put(row.getHour(), row.getClicks() == null ? 0L : row.getClicks());
        }
        List<HourlyClicks> series = new ArrayList<>(24);
        for (int hour = 0; hour < 24; hour++) {
            series.add(new HourlyClicks(hour, clicksByHour.getOrDefault(hour, 0L)));
        }
        return series;
    }

    private static List<BreakdownItem> toBreakdown(List<NameCountProjection> rows) {
        return rows.stream()
                .map(row -> new BreakdownItem(row.getName(), row.getClicks() == null ? 0L : row.getClicks()))
                .toList();
    }

    private static List<RecentClick> toRecent(List<RecentClickProjection> rows) {
        return rows.stream()
                .map(row -> new RecentClick(
                        row.getClickedAt(),
                        row.getReferrer(),
                        row.getDeviceType(),
                        row.getBrowser(),
                        row.getOperatingSystem(),
                        row.getShortCode()))
                .toList();
    }

    private static TopLink toTopLink(TopLinkProjection row) {
        return new TopLink(row.getId(), row.getShortCode(), row.getOriginalUrl(),
                row.getClicks() == null ? 0L : row.getClicks());
    }

    private static double averagePerDay(long clicks, int days) {
        return Math.round((clicks / (double) days) * 100.0) / 100.0;
    }

    /** Inclusive UTC date range, defaulting to the last 30 days ending today. */
    public record DateRange(LocalDate from, LocalDate to) {

        public static DateRange resolve(LocalDate from, LocalDate to) {
            LocalDate end = to != null ? to : LocalDate.now(ZoneOffset.UTC);
            LocalDate start = from != null ? from : end.minusDays(DEFAULT_RANGE_DAYS - 1L);
            if (start.isAfter(end)) {
                throw new BadRequestException("'from' must not be after 'to'");
            }
            long days = ChronoUnit.DAYS.between(start, end) + 1;
            if (days > MAX_RANGE_DAYS) {
                throw new BadRequestException("Date range must not exceed " + MAX_RANGE_DAYS + " days");
            }
            return new DateRange(start, end);
        }

        public int days() {
            return (int) (ChronoUnit.DAYS.between(from, to) + 1);
        }

        public Instant fromInclusive() {
            return from.atStartOfDay(ZoneOffset.UTC).toInstant();
        }

        public Instant toExclusive() {
            return to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        }
    }
}
