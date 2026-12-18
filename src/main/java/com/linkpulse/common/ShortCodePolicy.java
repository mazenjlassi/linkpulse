package com.linkpulse.common;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Single source of truth for short-code syntax and reserved words.
 * <p>
 * Reserved words are compared case-insensitively so that a custom alias such as {@code API} can never
 * shadow an application path.
 */
public final class ShortCodePolicy {

    public static final int MIN_LENGTH = 3;
    public static final int MAX_LENGTH = 32;
    public static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{3,32}$");

    private static final Set<String> RESERVED = Set.of(
            "api", "actuator", "swagger-ui", "swagger-ui.html", "v3", "error",
            "favicon.ico", "health", "metrics", "prometheus", "robots.txt",
            "login", "register", "static", "assets", "webjars",
            "admin", "urls", "analytics", "users", "auth"
    );

    private ShortCodePolicy() {
    }

    public static boolean isValidFormat(String code) {
        return code != null && CODE_PATTERN.matcher(code).matches();
    }

    public static boolean isReserved(String code) {
        return code != null && RESERVED.contains(code.toLowerCase(Locale.ROOT));
    }
}
