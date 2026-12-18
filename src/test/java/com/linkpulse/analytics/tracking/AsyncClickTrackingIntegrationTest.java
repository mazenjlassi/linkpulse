package com.linkpulse.analytics.tracking;

import com.linkpulse.support.AbstractIntegrationTest;
import com.linkpulse.support.HttpResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Separate context with the real asynchronous executor enabled: redirects return before clicks are persisted and
 * the background worker catches up. Every test waits for its background work before finishing so the shared
 * executor is quiescent when the next test truncates the database.
 */
@TestPropertySource(properties = "linkpulse.analytics.async.enabled=true")
class AsyncClickTrackingIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ClickMetrics clickMetrics;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Test
    void redirectRespondsImmediatelyAndClicksArePersistedAsynchronously() {
        AuthSession session = registerAndLogin("async@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/async-target");

        long recordedBefore = clickMetrics.recordedTotal();

        for (int i = 0; i < 5; i++) {
            HttpResult response = click(link.shortCode(), i % 2 == 0 ? CHROME_DESKTOP_UA : SAFARI_IPHONE_UA,
                    "https://www.github.com/org/repo");
            assertThat(response.status()).isEqualTo(302);
            assertThat(response.header("Location")).isEqualTo("https://example.com/async-target");
        }

        // The background analytics workers catch up shortly after the redirects were served.
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(clickMetrics.recordedTotal() - recordedBefore).isEqualTo(5);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM click_events WHERE short_url_id = ?", Long.class, link.id()))
                    .isEqualTo(5L);
        });

        assertThat(jdbcTemplate.queryForObject(
                "SELECT total_clicks FROM short_urls WHERE id = ?", Long.class, link.id())).isEqualTo(5L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT clicks FROM daily_click_stats WHERE short_url_id = ?", Long.class, link.id()))
                .isEqualTo(5L);
        assertThat(clickMetrics.failedTotal()).isZero();
        assertThat(clickMetrics.droppedTotal()).isZero();

        // Analytics reflect the asynchronously recorded clicks.
        HttpResult analytics = get("/api/analytics/" + link.id(), session.accessToken());
        assertThat(analytics.status()).isEqualTo(200);
        assertThat(analytics.json().get("totalClicks").asLong()).isEqualTo(5L);
        assertThat(analytics.json().get("clicksInPeriod").asLong()).isEqualTo(5L);
        assertThat(analytics.json().get("byDevice").get(0).get("name").asText()).isEqualTo("DESKTOP");
        assertThat(analytics.json().get("byDevice").get(0).get("clicks").asLong()).isEqualTo(3L);
        assertThat(analytics.json().get("byDevice").get(1).get("name").asText()).isEqualTo("MOBILE");
    }

    @Test
    void deletingALinkRemovesItsClicksAndRedirectsForOtherLinksContinue() {
        AuthSession session = registerAndLogin("async-deleted@example.com");
        CreatedLink deleted = createLinkOk(session, "https://example.com/will-be-deleted");
        CreatedLink kept = createLinkOk(session, "https://example.com/kept");

        long recordedBefore = clickMetrics.recordedTotal();
        assertThat(click(deleted.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM click_events WHERE short_url_id = ?", Long.class, deleted.id()))
                        .isEqualTo(1L));

        assertThat(delete("/api/urls/" + deleted.id(), session.accessToken()).status()).isEqualTo(204);
        // Click history cascades with the link.
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM click_events WHERE short_url_id = ?", Long.class, deleted.id())).isZero();

        assertThat(click(kept.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM click_events WHERE short_url_id = ?", Long.class, kept.id()))
                    .isEqualTo(1L);
            assertThat(clickMetrics.recordedTotal() - recordedBefore).isEqualTo(2L);
        });
        assertThat(clickMetrics.failedTotal()).isZero();
    }

    @Test
    void eventForAMissingLinkFailsQuietlyAndIncrementsFailureMetric() {
        AuthSession session = registerAndLogin("async-missing@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/still-works");

        long failedBefore = clickMetrics.failedTotal();
        long recordedBefore = clickMetrics.recordedTotal();
        eventPublisher.publishEvent(new ClickRecordedEvent(999_999L, Instant.now(), null, "curl/8.5.0"));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(clickMetrics.failedTotal() - failedBefore).isEqualTo(1L));

        // The worker is still healthy and handles subsequent clicks.
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(clickMetrics.recordedTotal() - recordedBefore).isEqualTo(1L));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM click_events WHERE short_url_id = 999999", Long.class)).isZero();
    }
}
