package com.linkpulse.common.util;

import com.linkpulse.common.exception.BadRequestException;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * Validates and normalises destination URLs. Only absolute {@code http}/{@code https} URLs are accepted;
 * this prevents open-redirect abuse through schemes such as {@code javascript:} or {@code data:}.
 */
public final class UrlValidator {

    public static final int MAX_LENGTH = 2048;

    private UrlValidator() {
    }

    public static String validateAndNormalize(String rawUrl) {
        if (rawUrl == null) {
            throw new BadRequestException("URL is required");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_LENGTH) {
            throw new BadRequestException("URL must be between 1 and " + MAX_LENGTH + " characters");
        }
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException ex) {
            throw new BadRequestException("URL is not a valid URI");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new BadRequestException("Only http and https URLs are supported");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BadRequestException("URL must include a valid host");
        }
        if (uri.getRawUserInfo() != null) {
            throw new BadRequestException("URLs containing embedded credentials are not allowed");
        }
        return trimmed;
    }
}
