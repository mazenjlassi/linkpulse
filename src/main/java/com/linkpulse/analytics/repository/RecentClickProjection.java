package com.linkpulse.analytics.repository;

import com.linkpulse.analytics.entity.Browser;
import com.linkpulse.analytics.entity.DeviceType;
import com.linkpulse.analytics.entity.OperatingSystem;

import java.time.Instant;

/** Latest raw click events, enriched with the short code they belong to. */
public interface RecentClickProjection {
    Instant getClickedAt();

    String getReferrer();

    DeviceType getDeviceType();

    Browser getBrowser();

    OperatingSystem getOperatingSystem();

    String getShortCode();
}
