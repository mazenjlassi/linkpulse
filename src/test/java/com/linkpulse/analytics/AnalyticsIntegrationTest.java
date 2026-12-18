package com.linkpulse.analytics;

import com.fasterxml.jackson.databind.JsonNode;
import com.linkpulse.cache.AnalyticsCache;
import com.linkpulse.support.AbstractIntegrationTest;
import com.linkpulse.support.HttpResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class AnalyticsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private AnalyticsCache analyticsCache;

    @Test
    void clicksAreAggregatedIntoLinkAnalyticsAndDashboard() {
        AuthSession session = registerAndLogin("analytics@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/tracked");

        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, "https://www.github.com/org/repo?tab=readme").status()).isEqualTo(302);
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        assertThat(click(link.shortCode(), SAFARI_IPHONE_UA, "https://news.ycombinator.com/item?id=1").status()).isEqualTo(302);

        // Persistence checks: denormalised counter, daily rollup and raw events (referrer reduced to host).
        assertThat(jdbcTemplate.queryForObject("SELECT total_clicks FROM short_urls WHERE id = ?", Long.class, link.id()))
                .isEqualTo(3L);
        assertThat(jdbcTemplate.queryForObject("SELECT clicks FROM daily_click_stats WHERE short_url_id = ?", Long.class, link.id()))
                .isEqualTo(3L);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM click_events WHERE short_url_id = ?", Long.class, link.id()))
                .isEqualTo(3L);
        assertThat(jdbcTemplate.queryForList(
                "SELECT referrer FROM click_events WHERE short_url_id = ? ORDER BY id", String.class, link.id()))
                .containsExactly("github.com", null, "news.ycombinator.com");

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        HttpResult response = get("/api/analytics/" + link.id(), session.accessToken());
        assertThat(response.status()).isEqualTo(200);
        JsonNode body = response.json();
        assertThat(body.get("linkId").asLong()).isEqualTo(link.id());
        assertThat(body.get("shortCode").asText()).isEqualTo(link.shortCode());
        assertThat(body.get("originalUrl").asText()).isEqualTo("https://example.com/tracked");
        assertThat(body.get("totalClicks").asLong()).isEqualTo(3L);
        assertThat(body.get("to").asText()).isEqualTo(today.toString());
        assertThat(body.get("from").asText()).isEqualTo(today.minusDays(29).toString());
        assertThat(body.get("clicksInPeriod").asLong()).isEqualTo(3L);
        assertThat(body.get("averageClicksPerDay").asDouble()).isEqualTo(0.1);

        // Daily series: 30 entries, today has all clicks, all other days zero.
        JsonNode perDay = body.get("clicksPerDay");
        assertThat(perDay).hasSize(30);
        long seriesTotal = 0;
        for (JsonNode day : perDay) {
            seriesTotal += day.get("clicks").asLong();
            if (day.get("date").asText().equals(today.toString())) {
                assertThat(day.get("clicks").asLong()).isEqualTo(3L);
            } else {
                assertThat(day.get("clicks").asLong()).isZero();
            }
        }
        assertThat(seriesTotal).isEqualTo(3L);

        // Hourly distribution: all 24 hours present and total equals period clicks.
        JsonNode perHour = body.get("clicksPerHour");
        assertThat(perHour).hasSize(24);
        long hourlyTotal = 0;
        for (int h = 0; h < 24; h++) {
            assertThat(perHour.get(h).get("hour").asInt()).isEqualTo(h);
            hourlyTotal += perHour.get(h).get("clicks").asLong();
        }
        assertThat(hourlyTotal).isEqualTo(3L);

        assertThat(body.get("byDevice")).hasSize(2);
        assertThat(body.get("byDevice").get(0).get("name").asText()).isEqualTo("DESKTOP");
        assertThat(body.get("byDevice").get(0).get("clicks").asLong()).isEqualTo(2L);
        assertThat(body.get("byDevice").get(1).get("name").asText()).isEqualTo("MOBILE");
        assertThat(body.get("byDevice").get(1).get("clicks").asLong()).isEqualTo(1L);

        assertThat(body.get("byBrowser").get(0).get("name").asText()).isEqualTo("CHROME");
        assertThat(body.get("byBrowser").get(0).get("clicks").asLong()).isEqualTo(2L);
        assertThat(body.get("byOs").get(0).get("name").asText()).isEqualTo("WINDOWS");
        assertThat(body.get("byOs").get(0).get("clicks").asLong()).isEqualTo(2L);

        // Three referrers with one click each, ordered by name ascending as tie-breaker; missing referrer -> direct.
        assertThat(body.get("byReferrer")).hasSize(3);
        assertThat(body.get("byReferrer").get(0).get("name").asText()).isEqualTo("direct");
        assertThat(body.get("byReferrer").get(1).get("name").asText()).isEqualTo("github.com");
        assertThat(body.get("byReferrer").get(2).get("name").asText()).isEqualTo("news.ycombinator.com");

        // Recent raw clicks, newest first, enriched with the short code.
        JsonNode recent = body.get("recentClicks");
        assertThat(recent).hasSize(3);
        assertThat(recent.get(0).get("shortCode").asText()).isEqualTo(link.shortCode());
        assertThat(recent.get(0).get("referrer").asText()).isEqualTo("news.ycombinator.com");
        assertThat(recent.get(0).get("deviceType").asText()).isEqualTo("MOBILE");
        assertThat(recent.get(0).get("browser").asText()).isEqualTo("SAFARI");
        assertThat(recent.get(0).get("operatingSystem").asText()).isEqualTo("IOS");

        // Dashboard aggregates the user's links.
        HttpResult dashboard = get("/api/analytics/dashboard", session.accessToken());
        assertThat(dashboard.status()).isEqualTo(200);
        JsonNode dash = dashboard.json();
        assertThat(dash.get("totalLinks").asLong()).isEqualTo(1L);
        assertThat(dash.get("activeLinks").asLong()).isEqualTo(1L);
        assertThat(dash.get("totalClicks").asLong()).isEqualTo(3L);
        assertThat(dash.get("clicksInPeriod").asLong()).isEqualTo(3L);
        assertThat(dash.get("clicksPerDay")).hasSize(30);
        assertThat(dash.get("topLinks")).hasSize(1);
        assertThat(dash.get("topLinks").get(0).get("id").asLong()).isEqualTo(link.id());
        assertThat(dash.get("topLinks").get(0).get("clicks").asLong()).isEqualTo(3L);
        assertThat(dash.get("recentClicks")).hasSize(3);
    }

    @Test
    void dateRangeParametersFilterTheSeriesAndInvalidRangesAreRejected() {
        AuthSession session = registerAndLogin("daterange@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/ranged");
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate tenDaysAgo = today.minusDays(10);
        jdbcTemplate.update("INSERT INTO daily_click_stats (short_url_id, day, clicks) VALUES (?, ?, ?)",
                link.id(), tenDaysAgo, 4L);

        HttpResult ranged = get("/api/analytics/" + link.id() + "?from=" + tenDaysAgo + "&to=" + today,
                session.accessToken());
        assertThat(ranged.status()).isEqualTo(200);
        JsonNode body = ranged.json();
        assertThat(body.get("from").asText()).isEqualTo(tenDaysAgo.toString());
        assertThat(body.get("to").asText()).isEqualTo(today.toString());
        assertThat(body.get("clicksInPeriod").asLong()).isEqualTo(5L);
        // 5 clicks / 11 days = 0.4545... -> 0.45 rounded to two decimals.
        assertThat(body.get("averageClicksPerDay").asDouble()).isEqualTo(0.45);
        assertThat(body.get("clicksPerDay")).hasSize(11);
        assertThat(body.get("clicksPerDay").get(0).get("date").asText()).isEqualTo(tenDaysAgo.toString());
        assertThat(body.get("clicksPerDay").get(0).get("clicks").asLong()).isEqualTo(4L);
        assertThat(body.get("clicksPerDay").get(10).get("clicks").asLong()).isEqualTo(1L);

        // Single-day range.
        HttpResult singleDay = get("/api/analytics/" + link.id() + "?from=" + today + "&to=" + today,
                session.accessToken());
        assertThat(singleDay.status()).isEqualTo(200);
        assertThat(singleDay.json().get("clicksPerDay")).hasSize(1);
        assertThat(singleDay.json().get("clicksInPeriod").asLong()).isEqualTo(1L);

        // Validation.
        HttpResult reversed = get("/api/analytics/" + link.id() + "?from=" + today + "&to=" + tenDaysAgo,
                session.accessToken());
        assertThat(reversed.status()).isEqualTo(400);
        assertThat(reversed.json().get("message").asText()).contains("'from' must not be after 'to'");

        LocalDate tooEarly = today.minusDays(400);
        HttpResult tooLong = get("/api/analytics/" + link.id() + "?from=" + tooEarly + "&to=" + today,
                session.accessToken());
        assertThat(tooLong.status()).isEqualTo(400);
        assertThat(tooLong.json().get("message").asText()).contains("366");

        HttpResult malformed = get("/api/analytics/" + link.id() + "?from=not-a-date", session.accessToken());
        assertThat(malformed.status()).isEqualTo(400);
    }

    @Test
    void analyticsAreCachedAndVersionInvalidatedOnLinkChangesButNotOnClicks() {
        AuthSession session = registerAndLogin("versioned@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/versioned");
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String from = today.minusDays(29).toString();
        String to = today.toString();
        String versionKey = "analytics:user:" + session.userId() + ":version";
        String v0Key = "analytics:link:" + link.id() + ":v0:" + from + ":" + to;

        long hitsBefore = analyticsCache.hitsTotal();
        long missesBefore = analyticsCache.missesTotal();

        HttpResult first = get("/api/analytics/" + link.id(), session.accessToken());
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.json().get("totalClicks").asLong()).isEqualTo(1L);
        assertThat(analyticsCache.missesTotal() - missesBefore).isEqualTo(1);
        assertThat(redisTemplate.hasKey(v0Key)).isTrue();
        assertThat(redisTemplate.getExpire(v0Key)).isBetween(1L, 60L);

        HttpResult second = get("/api/analytics/" + link.id(), session.accessToken());
        assertThat(second.status()).isEqualTo(200);
        assertThat(analyticsCache.hitsTotal() - hitsBefore).isEqualTo(1);
        assertThat(redisTemplate.hasKey("analytics:user:" + session.userId() + ":v0:dashboard:" + from + ":" + to))
                .isFalse();

        // Change the underlying data directly in PostgreSQL, bypassing the application's invalidation hooks.
        jdbcTemplate.update("UPDATE short_urls SET total_clicks = 50 WHERE id = ?", link.id());
        jdbcTemplate.update("UPDATE daily_click_stats SET clicks = 50 WHERE short_url_id = ?", link.id());

        // The cached response is still served...
        HttpResult stillCached = get("/api/analytics/" + link.id(), session.accessToken());
        assertThat(stillCached.json().get("totalClicks").asLong()).isEqualTo(1L);
        assertThat(stillCached.json().get("clicksInPeriod").asLong()).isEqualTo(1L);

        // ...until a link mutation bumps the user's analytics version.
        HttpResult updated = updateLink(session, link.id(), "https://example.com/versioned", true, "Renamed", null);
        assertThat(updated.status()).isEqualTo(200);
        assertThat(redisTemplate.opsForValue().get(versionKey)).isEqualTo("1");

        HttpResult fresh = get("/api/analytics/" + link.id(), session.accessToken());
        assertThat(fresh.status()).isEqualTo(200);
        assertThat(fresh.json().get("totalClicks").asLong()).isEqualTo(50L);
        assertThat(fresh.json().get("clicksInPeriod").asLong()).isEqualTo(50L);
        String v1Key = "analytics:link:" + link.id() + ":v1:" + from + ":" + to;
        assertThat(redisTemplate.hasKey(v1Key)).isTrue();

        // New clicks do NOT bump the version: freshness is bounded by the short analytics TTL.
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        assertThat(redisTemplate.opsForValue().get(versionKey)).isEqualTo("1");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT total_clicks FROM short_urls WHERE id = ?", Long.class, link.id())).isEqualTo(51L);
        HttpResult stillV1 = get("/api/analytics/" + link.id(), session.accessToken());
        assertThat(stillV1.json().get("totalClicks").asLong()).isEqualTo(50L);

        // Once the TTL-expired entry disappears, the same key is recomputed with fresh numbers.
        redisTemplate.delete(v1Key);
        HttpResult recomputed = get("/api/analytics/" + link.id(), session.accessToken());
        assertThat(recomputed.json().get("totalClicks").asLong()).isEqualTo(51L);
        assertThat(recomputed.json().get("clicksInPeriod").asLong()).isEqualTo(51L);
    }

    @Test
    void dashboardIsCachedAsWell() {
        AuthSession session = registerAndLogin("dashcache@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/dash");
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String key = "analytics:user:" + session.userId() + ":v0:dashboard:"
                + today.minusDays(29) + ":" + today;

        long hitsBefore = analyticsCache.hitsTotal();
        assertThat(get("/api/analytics/dashboard", session.accessToken()).status()).isEqualTo(200);
        assertThat(redisTemplate.hasKey(key)).isTrue();
        assertThat(redisTemplate.getExpire(key)).isBetween(1L, 60L);

        HttpResult cached = get("/api/analytics/dashboard", session.accessToken());
        assertThat(cached.status()).isEqualTo(200);
        assertThat(cached.json().get("totalLinks").asLong()).isEqualTo(1L);
        assertThat(analyticsCache.hitsTotal() - hitsBefore).isEqualTo(1);
    }

    @Test
    void linkAnalyticsAreScopedToTheOwnerButAdminsCanViewAnyLink() {
        AuthSession alice = registerAndLogin("alice-analytics@example.com");
        AuthSession bob = registerAndLogin("bob-analytics@example.com");
        CreatedLink link = createLinkOk(alice, "https://example.com/alice-only");
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);

        HttpResult forbidden = get("/api/analytics/" + link.id(), bob.accessToken());
        assertThat(forbidden.status()).isEqualTo(404);

        HttpResult unknown = get("/api/analytics/999999", alice.accessToken());
        assertThat(unknown.status()).isEqualTo(404);

        AuthSession admin = createAdminAndLogin("admin-analytics@example.com");
        HttpResult adminView = get("/api/analytics/" + link.id(), admin.accessToken());
        assertThat(adminView.status()).isEqualTo(200);
        assertThat(adminView.json().get("totalClicks").asLong()).isEqualTo(1L);

        // Deleting the link makes its analytics unreachable.
        assertThat(delete("/api/urls/" + link.id(), alice.accessToken()).status()).isEqualTo(204);
        assertThat(get("/api/analytics/" + link.id(), alice.accessToken()).status()).isEqualTo(404);
    }
}
