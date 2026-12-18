package com.linkpulse.analytics.tracking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Consumes {@link ClickRecordedEvent} on the analytics executor, off the redirect request thread.
 * All exceptions are swallowed (and counted) here: analytics must never break or slow down a redirect.
 */
@Component
public class ClickTrackingListener {

    private static final Logger log = LoggerFactory.getLogger(ClickTrackingListener.class);

    private final ClickTrackingService clickTrackingService;
    private final ClickMetrics metrics;

    public ClickTrackingListener(ClickTrackingService clickTrackingService, ClickMetrics metrics) {
        this.clickTrackingService = clickTrackingService;
        this.metrics = metrics;
    }

    @Async("analyticsExecutor")
    @EventListener
    public void handle(ClickRecordedEvent event) {
        try {
            clickTrackingService.recordClick(event);
            metrics.markRecorded();
        } catch (DataIntegrityViolationException ex) {
            // The link was deleted after the redirect was issued: its FK no longer exists. Drop the event.
            metrics.markFailed();
            log.debug("Dropping click for deleted link id={}", event.shortUrlId());
        } catch (Exception ex) {
            metrics.markFailed();
            log.error("Failed to record click for link id={}", event.shortUrlId(), ex);
        }
    }
}
