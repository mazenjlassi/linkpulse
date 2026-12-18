package com.linkpulse.analytics.repository;

/** Generic "label -> count" projection used by every breakdown query. */
public interface NameCountProjection {
    String getName();

    Long getClicks();
}
