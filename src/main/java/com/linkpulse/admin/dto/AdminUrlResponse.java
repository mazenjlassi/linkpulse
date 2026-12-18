package com.linkpulse.admin.dto;

import com.linkpulse.url.entity.ShortUrl;

import java.time.Instant;

public record AdminUrlResponse(
        Long id,
        String shortCode,
        String originalUrl,
        String title,
        Long ownerId,
        String ownerEmail,
        boolean active,
        boolean expired,
        long totalClicks,
        Instant expiresAt,
        Instant createdAt
) {
    public static AdminUrlResponse from(ShortUrl url) {
        return new AdminUrlResponse(
                url.getId(),
                url.getShortCode(),
                url.getOriginalUrl(),
                url.getTitle(),
                url.getUser().getId(),
                url.getUser().getEmail(),
                url.isActive(),
                url.isExpiredAt(Instant.now()),
                url.getTotalClicks(),
                url.getExpiresAt(),
                url.getCreatedAt()
        );
    }
}
