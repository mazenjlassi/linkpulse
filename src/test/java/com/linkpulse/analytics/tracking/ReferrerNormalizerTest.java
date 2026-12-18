package com.linkpulse.analytics.tracking;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReferrerNormalizerTest {

    @Test
    void reducesReferrerToLowercaseHostWithoutWww() {
        assertThat(ReferrerNormalizer.normalize("https://www.GitHub.com/org/repo?tab=readme#top")).isEqualTo("github.com");
        assertThat(ReferrerNormalizer.normalize("http://news.ycombinator.com/item?id=123")).isEqualTo("news.ycombinator.com");
    }

    @Test
    void acceptsSchemeLessHosts() {
        assertThat(ReferrerNormalizer.normalize("blog.example.org/posts/1")).isEqualTo("blog.example.org");
    }

    @Test
    void dropsPathAndQuerySoNoSensitiveContentIsStored() {
        assertThat(ReferrerNormalizer.normalize("https://mail.example.com/inbox?token=secret")).isEqualTo("mail.example.com");
    }

    @Test
    void returnsNullForMissingOrUnusableReferrers() {
        assertThat(ReferrerNormalizer.normalize(null)).isNull();
        assertThat(ReferrerNormalizer.normalize("")).isNull();
        assertThat(ReferrerNormalizer.normalize("   ")).isNull();
        assertThat(ReferrerNormalizer.normalize("http://exa mple.com/bad")).isNull();
        assertThat(ReferrerNormalizer.normalize("::::")).isNull();
    }
}
