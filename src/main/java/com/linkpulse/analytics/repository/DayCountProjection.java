package com.linkpulse.analytics.repository;

import java.time.LocalDate;

/** Aggregated clicks for one UTC day. */
public interface DayCountProjection {
    LocalDate getDay();

    Long getClicks();
}
