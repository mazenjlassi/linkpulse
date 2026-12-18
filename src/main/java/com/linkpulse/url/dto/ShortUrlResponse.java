package com.linkpulse.url.dto;

import com.linkpulse.url.entity.ShortUrl;

import java.time.Instant;

public record ShortUrlResponse(
        Long id,
        String shortUrl,
        String shortCode,
        String originalUrl,
        String title,
        boolean active,
        boolean expired,
        long totalClicks,
        Instant expiresAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static ShortUrlResponse from(ShortUrl url, String baseUrl) {
        Instant now = Instant.now();
        return new ShortUrlResponse(
                url.getId(),
                baseUrl + "/" + url.getShortCode(),
                url.getShortCode(),
                url.getOriginalUrl(),
                url.getTitle(),
                url.isActive(),
                url.isExpiredAt(now),
                url.getTotalClicks(),
                url.getExpiresAt(),
                url.getCreatedAt(),
                url.getUpdatedAt()
        );
    }
}
