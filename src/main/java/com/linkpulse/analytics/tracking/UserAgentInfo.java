package com.linkpulse.analytics.tracking;

import com.linkpulse.analytics.entity.Browser;
import com.linkpulse.analytics.entity.DeviceType;
import com.linkpulse.analytics.entity.OperatingSystem;

/**
 * Coarse, privacy-friendly classification derived from the User-Agent header.
 */
public record UserAgentInfo(DeviceType deviceType, Browser browser, OperatingSystem operatingSystem) {
}
