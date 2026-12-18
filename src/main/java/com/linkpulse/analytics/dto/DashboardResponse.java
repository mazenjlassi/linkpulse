package com.linkpulse.analytics.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Aggregated statistics across all links of one user for a date range (UTC days).
 */
public record DashboardResponse(
        long totalLinks,
        long activeLinks,
        long totalClicks,
        LocalDate from,
        LocalDate to,
        long clicksInPeriod,
        double averageClicksPerDay,
        List<DailyClicks> clicksPerDay,
        List<TopLink> topLinks,
        List<RecentClick> recentClicks
) {
}
