package com.linkpulse.analytics.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;

/**
 * Pre-aggregated click counter per link per UTC day. Rows are maintained with an atomic upsert
 * ({@code INSERT ... ON CONFLICT (short_url_id, day) DO UPDATE SET clicks = clicks + 1}), so concurrent
 * click workers never lose an increment. Dashboard and per-link daily series read this small table
 * instead of scanning {@code click_events}.
 */
@Entity
@Table(name = "daily_click_stats")
public class DailyClickStat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "short_url_id", nullable = false)
    private Long shortUrlId;

    @Column(nullable = false)
    private LocalDate day;

    @Column(nullable = false)
    private long clicks;

    protected DailyClickStat() {
    }

    public Long getId() {
        return id;
    }

    public Long getShortUrlId() {
        return shortUrlId;
    }

    public LocalDate getDay() {
        return day;
    }

    public long getClicks() {
        return clicks;
    }
}
