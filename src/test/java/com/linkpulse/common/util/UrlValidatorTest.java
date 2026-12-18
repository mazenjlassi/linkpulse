package com.linkpulse.common.util;

import com.linkpulse.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UrlValidatorTest {

    @Test
    void acceptsHttpAndHttpsUrlsAndTrimsWhitespace() {
        assertThat(UrlValidator.validateAndNormalize("  https://example.com/articles/backend?x=1#section  "))
                .isEqualTo("https://example.com/articles/backend?x=1#section");
        assertThat(UrlValidator.validateAndNormalize("http://localhost:8080/health"))
                .isEqualTo("http://localhost:8080/health");
        assertThat(UrlValidator.validateAndNormalize("HTTPS://Example.com/Path"))
                .isEqualTo("HTTPS://Example.com/Path");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "example.com/no-scheme",
            "ftp://example.com/file",
            "javascript:alert(1)",
            "data:text/html,<h1>hi</h1>",
            "file:///etc/passwd",
            "https://",
            "https:///only-path",
            "https://user:pass@example.com/",
            "https://exa mple.com/path",
            "https://example.com/pa th"
    })
    void rejectsUnsupportedOrMalformedUrls(String candidate) {
        assertThatThrownBy(() -> UrlValidator.validateAndNormalize(candidate))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void rejectsNullBlankAndOverlongUrls() {
        assertThatThrownBy(() -> UrlValidator.validateAndNormalize(null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> UrlValidator.validateAndNormalize("   ")).isInstanceOf(BadRequestException.class);

        String tooLong = "https://example.com/" + "a".repeat(UrlValidator.MAX_LENGTH);
        assertThatThrownBy(() -> UrlValidator.validateAndNormalize(tooLong)).isInstanceOf(BadRequestException.class);
    }
}
