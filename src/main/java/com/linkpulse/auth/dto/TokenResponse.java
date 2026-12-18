package com.linkpulse.auth.dto;

/**
 * @param expiresIn access-token lifetime in seconds
 */
public record TokenResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn
) {
}
