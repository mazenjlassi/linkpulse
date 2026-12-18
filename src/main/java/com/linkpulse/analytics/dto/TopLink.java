package com.linkpulse.analytics.dto;

public record TopLink(
        Long id,
        String shortCode,
        String originalUrl,
        long clicks
) {
}
