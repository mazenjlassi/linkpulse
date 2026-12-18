package com.linkpulse.analytics.controller;

import com.linkpulse.analytics.dto.DashboardResponse;
import com.linkpulse.analytics.dto.LinkAnalyticsResponse;
import com.linkpulse.analytics.service.AnalyticsService;
import com.linkpulse.user.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/analytics")
@Tag(name = "Analytics", description = "Click statistics for links and user dashboards")
@SecurityRequirement(name = "bearerAuth")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/dashboard")
    @Operation(summary = "Dashboard statistics across all of the authenticated user's links",
            description = "Defaults to the last 30 UTC days. Cached in Redis for a short TTL; explicit link changes bump a version to invalidate instantly.")
    public DashboardResponse dashboard(@AuthenticationPrincipal UserPrincipal principal,
                                       @RequestParam(required = false)
                                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam(required = false)
                                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return analyticsService.getDashboard(principal.getId(), from, to);
    }

    @GetMapping("/{linkId}")
    @Operation(summary = "Analytics for one link",
            description = "Owners see their own links; administrators can inspect any link. Maximum range is 366 days.")
    public LinkAnalyticsResponse linkAnalytics(@AuthenticationPrincipal UserPrincipal principal,
                                               @PathVariable Long linkId,
                                               @Parameter(description = "First day (inclusive), ISO yyyy-MM-dd, UTC")
                                               @RequestParam(required = false)
                                               @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                               @Parameter(description = "Last day (inclusive), ISO yyyy-MM-dd, UTC")
                                               @RequestParam(required = false)
                                               @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return analyticsService.getLinkAnalytics(principal.getId(), principal.isAdmin(), linkId, from, to);
    }
}
