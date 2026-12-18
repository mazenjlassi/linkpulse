package com.linkpulse.analytics.service;

import com.linkpulse.analytics.dto.BreakdownItem;
import com.linkpulse.analytics.dto.DailyClicks;
import com.linkpulse.analytics.dto.DashboardResponse;
import com.linkpulse.analytics.dto.HourlyClicks;
import com.linkpulse.analytics.dto.LinkAnalyticsResponse;
import com.linkpulse.analytics.dto.TopLink;
import com.linkpulse.analytics.entity.DailyClickStat;
import com.linkpulse.analytics.repository.ClickEventRepository;
import com.linkpulse.analytics.repository.DailyClickStatRepository;
import com.linkpulse.analytics.repository.DayCountProjection;
import com.linkpulse.analytics.repository.HourCountProjection;
import com.linkpulse.analytics.repository.NameCountProjection;
import com.linkpulse.analytics.repository.RecentClickProjection;
import com.linkpulse.analytics.repository.TopLinkProjection;
import com.linkpulse.cache.AnalyticsCache;
import com.linkpulse.common.exception.BadRequestException;
import com.linkpulse.common.exception.ResourceNotFoundException;
import com.linkpulse.config.AppProperties;
import com.linkpulse.url.entity.ShortUrl;
import com.linkpulse.url.repository.ShortUrlRepository;
import com.linkpulse.user.Role;
import com.linkpulse.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalyticsServiceTest {

    private static final long USER_ID = 3L;
    private static final long LINK_ID = 11L;

    @Mock
    private ShortUrlRepository shortUrlRepository;
    @Mock
    private DailyClickStatRepository dailyClickStatRepository;
    @Mock
    private ClickEventRepository clickEventRepository;
    @Mock
    private AnalyticsCache analyticsCache;

    private AnalyticsService service;

    @BeforeEach
    void setUp() {
        service = new AnalyticsService(shortUrlRepository, dailyClickStatRepository, clickEventRepository, analyticsCache);
    }

    // ---- DateRange ---------------------------------------------------------------------------------------

    @Test
    void dateRangeDefaultsToLast30UtcDaysInclusive() {
        AnalyticsService.DateRange range = AnalyticsService.DateRange.resolve(null, null);
        LocalDate today = LocalDate.now(java.time.ZoneOffset.UTC);
        assertThat(range.to()).isEqualTo(today);
        assertThat(range.from()).isEqualTo(today.minusDays(29));
        assertThat(range.days()).isEqualTo(30);
    }

    @Test
    void dateRangeValidatesOrderAndMaximumSpan() {
        LocalDate from = LocalDate.of(2026, 1, 10);
        assertThat(AnalyticsService.DateRange.resolve(from, from).days()).isEqualTo(1);
        assertThat(AnalyticsService.DateRange.resolve(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)).days())
                .isEqualTo(365);
        assertThat(AnalyticsService.DateRange.resolve(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1)).days())
                .isEqualTo(366);

        assertThatThrownBy(() -> AnalyticsService.DateRange.resolve(LocalDate.of(2026, 2, 2), LocalDate.of(2026, 2, 1)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> AnalyticsService.DateRange.resolve(LocalDate.of(2024, 1, 1), LocalDate.of(2026, 1, 2)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void dateRangeBoundsAreUtcMidnightInclusiveToExclusive() {
        AnalyticsService.DateRange range = AnalyticsService.DateRange.resolve(
                LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18));
        assertThat(range.fromInclusive()).isEqualTo(Instant.parse("2026-12-17T00:00:00Z"));
        assertThat(range.toExclusive()).isEqualTo(Instant.parse("2026-12-19T00:00:00Z"));
    }

    // ---- Link analytics ------------------------------------------------------------------------------------

    @Test
    void linkAnalyticsReturnsCachedResponseWithoutTouchingDatabaseAggregations() {
        ShortUrl link = link(USER_ID, 5L);
        when(shortUrlRepository.findByIdAndUserId(LINK_ID, USER_ID)).thenReturn(Optional.of(link));
        when(analyticsCache.currentVersion(USER_ID)).thenReturn(2L);
        LinkAnalyticsResponse cached = sampleLinkAnalytics();
        when(analyticsCache.get("analytics:link:11:v2:2026-12-17:2026-12-18", LinkAnalyticsResponse.class))
                .thenReturn(Optional.of(cached));

        LinkAnalyticsResponse response = service.getLinkAnalytics(USER_ID, false, LINK_ID,
                LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18));

        assertThat(response).isSameAs(cached);
        verifyNoInteractions(dailyClickStatRepository, clickEventRepository);
    }

    @Test
    void linkAnalyticsOnMissComputesSeriesBreakdownsAndCachesUnderVersionedKey() {
        ShortUrl link = link(USER_ID, LINK_ID);
        when(shortUrlRepository.findByIdAndUserId(LINK_ID, USER_ID)).thenReturn(Optional.of(link));
        when(analyticsCache.currentVersion(USER_ID)).thenReturn(2L);
        when(analyticsCache.get(any(), eq(LinkAnalyticsResponse.class))).thenReturn(Optional.empty());

        LocalDate from = LocalDate.of(2026, 12, 17);
        LocalDate to = LocalDate.of(2026, 12, 19);
        DailyClickStat day17 = stat(LocalDate.of(2026, 12, 17), 2L);
        DailyClickStat day19 = stat(LocalDate.of(2026, 12, 19), 3L);
        HourCountProjection hour14 = hour(14, 5L);
        NameCountProjection mobile = name("MOBILE", 4L);
        NameCountProjection desktop = name("DESKTOP", 1L);
        NameCountProjection chrome = name("CHROME", 5L);
        NameCountProjection android = name("ANDROID", 3L);
        NameCountProjection github = name("github.com", 2L);
        NameCountProjection direct = name("direct", 3L);
        RecentClickProjection recentClick = recent(Instant.parse("2026-12-19T10:00:00Z"), "MOBILE", "abc123");

        when(dailyClickStatRepository.findByShortUrlIdAndDayBetweenOrderByDayAsc(LINK_ID, from, to))
                .thenReturn(List.of(day17, day19));
        when(clickEventRepository.countByHourOfDay(eq(LINK_ID), any(), any())).thenReturn(List.of(hour14));
        when(clickEventRepository.countByDeviceType(eq(LINK_ID), any(), any())).thenReturn(List.of(mobile, desktop));
        when(clickEventRepository.countByBrowser(eq(LINK_ID), any(), any())).thenReturn(List.of(chrome));
        when(clickEventRepository.countByOperatingSystem(eq(LINK_ID), any(), any())).thenReturn(List.of(android));
        when(clickEventRepository.countByReferrer(eq(LINK_ID), any(), any())).thenReturn(List.of(github, direct));
        when(clickEventRepository.findRecentByShortUrlId(eq(LINK_ID), any(Pageable.class)))
                .thenReturn(List.of(recentClick));

        LinkAnalyticsResponse response = service.getLinkAnalytics(USER_ID, false, LINK_ID, from, to);

        assertThat(response.linkId()).isEqualTo(LINK_ID);
        assertThat(response.shortCode()).isEqualTo("abc123");
        assertThat(response.originalUrl()).isEqualTo("https://example.com/target");
        assertThat(response.totalClicks()).isEqualTo(5L);
        assertThat(response.clicksInPeriod()).isEqualTo(5L);
        // 5 clicks over 3 days = 1.67 (rounded to 2 decimals)
        assertThat(response.averageClicksPerDay()).isEqualTo(1.67);
        // Days without data are filled with zeros.
        assertThat(response.clicksPerDay()).containsExactly(
                new DailyClicks(LocalDate.of(2026, 12, 17), 2L),
                new DailyClicks(LocalDate.of(2026, 12, 18), 0L),
                new DailyClicks(LocalDate.of(2026, 12, 19), 3L));
        // All 24 hours are present.
        assertThat(response.clicksPerHour()).hasSize(24);
        assertThat(response.clicksPerHour().get(14)).isEqualTo(new HourlyClicks(14, 5L));
        assertThat(response.clicksPerHour().get(0)).isEqualTo(new HourlyClicks(0, 0L));
        assertThat(response.byDevice()).containsExactly(new BreakdownItem("MOBILE", 4L), new BreakdownItem("DESKTOP", 1L));
        assertThat(response.byBrowser()).containsExactly(new BreakdownItem("CHROME", 5L));
        assertThat(response.byOs()).containsExactly(new BreakdownItem("ANDROID", 3L));
        assertThat(response.byReferrer()).containsExactly(new BreakdownItem("github.com", 2L), new BreakdownItem("direct", 3L));
        assertThat(response.recentClicks()).hasSize(1);
        assertThat(response.recentClicks().get(0).shortCode()).isEqualTo("abc123");

        ArgumentCaptor<LinkAnalyticsResponse> cached = ArgumentCaptor.forClass(LinkAnalyticsResponse.class);
        verify(analyticsCache).put(eq("analytics:link:11:v2:2026-12-17:2026-12-19"), cached.capture());
        assertThat(cached.getValue()).isEqualTo(response);
        verify(analyticsCache, never()).bumpVersion(anyLong());
    }

    @Test
    void linkOwnedBySomeoneElseIsNotFoundForRegularUsersButVisibleToAdmins() {
        ShortUrl link = link(USER_ID, 5L);
        when(shortUrlRepository.findByIdAndUserId(LINK_ID, 99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getLinkAnalytics(99L, false, LINK_ID, null, null))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(analyticsCache, dailyClickStatRepository, clickEventRepository);

        when(shortUrlRepository.findById(LINK_ID)).thenReturn(Optional.of(link));
        when(analyticsCache.currentVersion(USER_ID)).thenReturn(0L);
        when(analyticsCache.get(any(), eq(LinkAnalyticsResponse.class))).thenReturn(Optional.of(sampleLinkAnalytics()));

        LinkAnalyticsResponse adminView = service.getLinkAnalytics(1L, true, LINK_ID,
                LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18));
        assertThat(adminView).isNotNull();
        verify(shortUrlRepository).findById(LINK_ID);
    }

    // ---- Dashboard -----------------------------------------------------------------------------------------

    @Test
    void dashboardOnMissAggregatesUserLinksClicksTopLinksAndRecentClicks() {
        when(analyticsCache.currentVersion(USER_ID)).thenReturn(0L);
        when(analyticsCache.get(any(), eq(DashboardResponse.class))).thenReturn(Optional.empty());
        when(shortUrlRepository.countByUserId(USER_ID)).thenReturn(4L);
        when(shortUrlRepository.countByUserIdAndActiveTrue(USER_ID)).thenReturn(3L);
        when(shortUrlRepository.sumTotalClicksByUserId(USER_ID)).thenReturn(10L);

        LocalDate from = LocalDate.of(2026, 12, 17);
        LocalDate to = LocalDate.of(2026, 12, 18);
        DayCountProjection day = mock(DayCountProjection.class);
        when(day.getDay()).thenReturn(LocalDate.of(2026, 12, 18));
        when(day.getClicks()).thenReturn(3L);
        when(dailyClickStatRepository.sumDailyClicksForUser(USER_ID, from, to)).thenReturn(List.of(day));

        TopLinkProjection top = mock(TopLinkProjection.class);
        when(top.getId()).thenReturn(LINK_ID);
        when(top.getShortCode()).thenReturn("abc123");
        when(top.getOriginalUrl()).thenReturn("https://example.com/target");
        when(top.getClicks()).thenReturn(3L);
        when(dailyClickStatRepository.findTopLinksForUser(eq(USER_ID), eq(from), eq(to), any(Pageable.class)))
                .thenReturn(List.of(top));
        RecentClickProjection recentRow = recent(Instant.parse("2026-12-18T09:00:00Z"), "DESKTOP", "abc123");
        when(clickEventRepository.findRecentByUserId(eq(USER_ID), any(Pageable.class)))
                .thenReturn(List.of(recentRow));

        DashboardResponse response = service.getDashboard(USER_ID, from, to);

        assertThat(response.totalLinks()).isEqualTo(4L);
        assertThat(response.activeLinks()).isEqualTo(3L);
        assertThat(response.totalClicks()).isEqualTo(10L);
        assertThat(response.clicksInPeriod()).isEqualTo(3L);
        assertThat(response.averageClicksPerDay()).isEqualTo(1.5);
        assertThat(response.clicksPerDay()).containsExactly(
                new DailyClicks(LocalDate.of(2026, 12, 17), 0L),
                new DailyClicks(LocalDate.of(2026, 12, 18), 3L));
        assertThat(response.topLinks()).containsExactly(
                new TopLink(LINK_ID, "abc123", "https://example.com/target", 3L));
        assertThat(response.recentClicks()).hasSize(1);

        verify(analyticsCache).put(eq("analytics:user:3:v0:dashboard:2026-12-17:2026-12-18"), any(DashboardResponse.class));
    }

    @Test
    void dashboardReturnsCachedResponseWhenPresent() {
        when(analyticsCache.currentVersion(USER_ID)).thenReturn(7L);
        DashboardResponse cached = new DashboardResponse(1, 1, 2, LocalDate.now(), LocalDate.now(), 0, 0.0,
                List.of(), List.of(), List.of());
        when(analyticsCache.get("analytics:user:3:v7:dashboard:2026-12-17:2026-12-18", DashboardResponse.class))
                .thenReturn(Optional.of(cached));

        assertThat(service.getDashboard(USER_ID, LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18)))
                .isSameAs(cached);
        verifyNoInteractions(shortUrlRepository, dailyClickStatRepository, clickEventRepository);
    }

    // ---- fixtures ------------------------------------------------------------------------------------------

    private static ShortUrl link(long userId, long linkId) {
        User owner = new User("owner@example.com", "hash", Role.USER);
        ReflectionTestUtils.setField(owner, "id", userId);
        ShortUrl link = new ShortUrl(owner, "https://example.com/target", "abc123", null, null);
        ReflectionTestUtils.setField(link, "id", linkId);
        ReflectionTestUtils.setField(link, "totalClicks", 5L);
        return link;
    }

    private static DailyClickStat stat(LocalDate day, long clicks) {
        DailyClickStat stat = mock(DailyClickStat.class);
        when(stat.getDay()).thenReturn(day);
        when(stat.getClicks()).thenReturn(clicks);
        return stat;
    }

    private static HourCountProjection hour(int hour, long clicks) {
        HourCountProjection projection = mock(HourCountProjection.class);
        when(projection.getHour()).thenReturn(hour);
        when(projection.getClicks()).thenReturn(clicks);
        return projection;
    }

    private static NameCountProjection name(String name, long clicks) {
        NameCountProjection projection = mock(NameCountProjection.class);
        when(projection.getName()).thenReturn(name);
        when(projection.getClicks()).thenReturn(clicks);
        return projection;
    }

    private static RecentClickProjection recent(Instant clickedAt, String device, String shortCode) {
        RecentClickProjection projection = mock(RecentClickProjection.class);
        when(projection.getClickedAt()).thenReturn(clickedAt);
        when(projection.getReferrer()).thenReturn("github.com");
        when(projection.getDeviceType()).thenReturn(com.linkpulse.analytics.entity.DeviceType.valueOf(device));
        when(projection.getBrowser()).thenReturn(com.linkpulse.analytics.entity.Browser.CHROME);
        when(projection.getOperatingSystem()).thenReturn(com.linkpulse.analytics.entity.OperatingSystem.WINDOWS);
        when(projection.getShortCode()).thenReturn(shortCode);
        return projection;
    }

    private static LinkAnalyticsResponse sampleLinkAnalytics() {
        return new LinkAnalyticsResponse(11L, "abc123", "https://example.com/target", 5L,
                LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18), 5L, 2.5,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }
}
