package com.linkpulse.analytics.dto;

import com.linkpulse.analytics.entity.Browser;
import com.linkpulse.analytics.entity.DeviceType;
import com.linkpulse.analytics.entity.OperatingSystem;

import java.time.Instant;

public record RecentClick(
        Instant clickedAt,
        String referrer,
        DeviceType deviceType,
        Browser browser,
        OperatingSystem operatingSystem,
        String shortCode
) {
}
