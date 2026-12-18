package com.linkpulse.url.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record CreateUrlRequest(
        @NotBlank @Size(max = 2048) String originalUrl,
        @Pattern(regexp = "^[A-Za-z0-9_-]{3,32}$",
                message = "must be 3-32 characters using letters, digits, '_' or '-'") String customAlias,
        @Size(max = 255) String title,
        @Future(message = "must be in the future") Instant expiresAt
) {
}
