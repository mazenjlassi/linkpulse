package com.linkpulse.analytics.tracking;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Reduces a Referer header to a lower-case host name (without a leading {@code www.}) or {@code null}
 * when the click was direct / the header is unusable. Paths and query strings are dropped, which keeps
 * referrer analytics small and avoids storing potentially sensitive URL content.
 */
public final class ReferrerNormalizer {

    public static final String DIRECT = "direct";
    private static final int MAX_LENGTH = 255;

    private ReferrerNormalizer() {
    }

    public static String normalize(String referrerHeader) {
        if (referrerHeader == null) {
            return null;
        }
        String trimmed = referrerHeader.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            URI uri = new URI(trimmed);
            String host = uri.getHost();
            if (host == null && !trimmed.contains("://")) {
                uri = new URI("https://" + trimmed);
                host = uri.getHost();
            }
            if (host == null || host.isBlank()) {
                return null;
            }
            String normalized = host.toLowerCase(Locale.ROOT);
            if (normalized.startsWith("www.")) {
                normalized = normalized.substring(4);
            }
            return normalized.length() > MAX_LENGTH ? normalized.substring(0, MAX_LENGTH) : normalized;
        } catch (URISyntaxException ex) {
            return null;
        }
    }
}
