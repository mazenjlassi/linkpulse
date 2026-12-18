package com.linkpulse.analytics.tracking;

/**
 * Fired by the redirect endpoint for every valid redirect. Handled asynchronously by {@link ClickTrackingListener}.
 * Deliberately carries no IP address or full user agent beyond what the listener needs to derive coarse dimensions.
 */
public record ClickRecordedEvent(
        Long shortUrlId,
        java.time.Instant clickedAt,
        String referrer,
        String userAgent
) {
}
