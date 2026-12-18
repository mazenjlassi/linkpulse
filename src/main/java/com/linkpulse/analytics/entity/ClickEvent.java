package com.linkpulse.analytics.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One raw click. Written asynchronously after the redirect response has already been sent.
 * Only coarse, privacy-friendly dimensions are stored (no IP address, no full user agent, no referrer path).
 */
@Entity
@Table(name = "click_events")
public class ClickEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "short_url_id", nullable = false)
    private Long shortUrlId;

    @Column(name = "clicked_at", nullable = false)
    private Instant clickedAt;

    @Column(length = 255)
    private String referrer;

    @Enumerated(EnumType.STRING)
    @Column(name = "device_type", nullable = false, length = 16)
    private DeviceType deviceType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Browser browser;

    @Enumerated(EnumType.STRING)
    @Column(name = "operating_system", nullable = false, length = 16)
    private OperatingSystem operatingSystem;

    protected ClickEvent() {
    }

    public ClickEvent(Long shortUrlId, Instant clickedAt, String referrer,
                      DeviceType deviceType, Browser browser, OperatingSystem operatingSystem) {
        this.shortUrlId = shortUrlId;
        this.clickedAt = clickedAt;
        this.referrer = referrer;
        this.deviceType = deviceType;
        this.browser = browser;
        this.operatingSystem = operatingSystem;
    }

    public Long getId() {
        return id;
    }

    public Long getShortUrlId() {
        return shortUrlId;
    }

    public Instant getClickedAt() {
        return clickedAt;
    }

    public String getReferrer() {
        return referrer;
    }

    public DeviceType getDeviceType() {
        return deviceType;
    }

    public Browser getBrowser() {
        return browser;
    }

    public OperatingSystem getOperatingSystem() {
        return operatingSystem;
    }
}
