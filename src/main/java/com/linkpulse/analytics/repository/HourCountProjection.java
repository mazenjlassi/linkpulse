package com.linkpulse.analytics.repository;

/** Clicks per UTC hour of day (0-23). */
public interface HourCountProjection {
    Integer getHour();

    Long getClicks();
}
