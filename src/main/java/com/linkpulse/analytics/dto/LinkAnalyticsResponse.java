package com.linkpulse.analytics.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Analytics for a single link.
 * <ul>
 *   <li>{@code totalClicks} – all-time counter (from {@code short_urls.total_clicks});</li>
 *   <li>{@code clicksInPeriod} and {@code clicksPerDay} – from the pre-aggregated {@code daily_click_stats} table;</li>
 *   <li>{@code clicksPerHour} – distribution by UTC hour-of-day over the selected period;</li>
 *   <li>breakdown lists are ordered by clicks descending;</li>
 *   <li>{@code recentClicks} – the 10 latest raw events regardless of the selected period;</li>
 *   <li>all days/hours are UTC.</li>
 * </ul>
 */
public record LinkAnalyticsResponse(
        Long linkId,
        String shortCode,
        String originalUrl,
        long totalClicks,
        LocalDate from,
        LocalDate to,
        long clicksInPeriod,
        double averageClicksPerDay,
        List<DailyClicks> clicksPerDay,
        List<HourlyClicks> clicksPerHour,
        List<BreakdownItem> byDevice,
        List<BreakdownItem> byBrowser,
        List<BreakdownItem> byOs,
        List<BreakdownItem> byReferrer,
        List<RecentClick> recentClicks
) {
}
