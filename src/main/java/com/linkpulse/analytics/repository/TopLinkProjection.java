package com.linkpulse.analytics.repository;

/** Link identity plus an aggregated click count over some window. */
public interface TopLinkProjection {
    Long getId();

    String getShortCode();

    String getOriginalUrl();

    Long getClicks();
}
