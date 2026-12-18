package com.linkpulse.url.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * Full replacement of a link's mutable fields. {@code title} and {@code expiresAt} are cleared when null,
 * the short code itself is immutable so already-shared links keep working.
 */
public record UpdateUrlRequest(
        @NotBlank @Size(max = 2048) String originalUrl,
        @Size(max = 255) String title,
        @Future(message = "must be in the future") Instant expiresAt,
        @NotNull Boolean active
) {
}
