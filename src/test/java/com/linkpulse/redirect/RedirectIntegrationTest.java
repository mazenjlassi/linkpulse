package com.linkpulse.redirect;

import com.linkpulse.support.AbstractIntegrationTest;
import com.linkpulse.support.HttpResult;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RedirectIntegrationTest extends AbstractIntegrationTest {

    @Test
    void firstRedirectLoadsFromDatabaseCachesWithJitteredTtlAndRespondsWith302() {
        AuthSession session = registerAndLogin("redirect@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/deep/link?a=1&b=2");

        HttpResult response = click(link.shortCode(), CHROME_DESKTOP_UA, "https://www.github.com/org/repo");

        assertThat(response.status()).isEqualTo(302);
        assertThat(response.header("Location")).isEqualTo("https://example.com/deep/link?a=1&b=2");
        assertThat(response.header("Cache-Control")).isEqualTo("no-store");
        assertThat(response.header("Pragma")).isEqualTo("no-cache");
        assertThat(response.body()).isEmpty();

        String cachedJson = redisTemplate.opsForValue().get(urlCacheKey(link.shortCode()));
        assertThat(cachedJson).isNotNull();
        assertThat(cachedJson).contains("\"found\":true");
        assertThat(cachedJson).contains("\"id\":" + link.id());
        assertThat(cachedJson).contains("\"originalUrl\":\"https://example.com/deep/link?a=1&b=2\"");
        assertThat(cachedJson).contains("\"active\":true");

        Long ttl = redisTemplate.getExpire(urlCacheKey(link.shortCode()));
        // 30m base TTL ± 5m jitter => [1500s, 2100s], with a little slack for scheduling.
        assertThat(ttl).isBetween(1490L, 2100L);
    }

    @Test
    void secondRedirectIsServedFromRedisWithoutTouchingPostgres() {
        AuthSession session = registerAndLogin("cache-hit@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/cached-destination");

        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);

        // Mutate PostgreSQL behind the application's back: a cache hit must keep serving the cached destination.
        jdbcTemplate.update("UPDATE short_urls SET original_url = ? WHERE id = ?",
                "https://example.com/db-only-change", link.id());

        HttpResult cachedResponse = click(link.shortCode(), CHROME_DESKTOP_UA, null);
        assertThat(cachedResponse.status()).isEqualTo(302);
        assertThat(cachedResponse.header("Location")).isEqualTo("https://example.com/cached-destination");

        // Once the key is gone (expiry/eviction), the next request repopulates from PostgreSQL.
        redisTemplate.delete(urlCacheKey(link.shortCode()));
        HttpResult freshResponse = click(link.shortCode(), CHROME_DESKTOP_UA, null);
        assertThat(freshResponse.status()).isEqualTo(302);
        assertThat(freshResponse.header("Location")).isEqualTo("https://example.com/db-only-change");
    }

    @Test
    void updatingALinkEvictsTheCacheEntryImmediatelyAfterCommit() {
        AuthSession session = registerAndLogin("invalidate@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/before");
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).header("Location"))
                .isEqualTo("https://example.com/before");
        assertThat(redisTemplate.hasKey(urlCacheKey(link.shortCode()))).isTrue();

        HttpResult updated = updateLink(session, link.id(), "https://example.com/after", true, "Updated", null);
        assertThat(updated.status()).isEqualTo(200);
        assertThat(redisTemplate.hasKey(urlCacheKey(link.shortCode()))).isFalse();

        HttpResult response = click(link.shortCode(), CHROME_DESKTOP_UA, null);
        assertThat(response.status()).isEqualTo(302);
        assertThat(response.header("Location")).isEqualTo("https://example.com/after");
        assertThat(redisTemplate.opsForValue().get(urlCacheKey(link.shortCode())))
                .contains("https://example.com/after");
    }

    @Test
    void disablingLinkReturns410WithReasonAndReEnablingRestoresRedirect() {
        AuthSession session = registerAndLogin("gone@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/active");
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);

        HttpResult disabled = updateLink(session, link.id(), "https://example.com/active", false, null, null);
        assertThat(disabled.status()).isEqualTo(200);
        assertThat(disabled.json().get("active").asBoolean()).isFalse();
        assertThat(redisTemplate.hasKey(urlCacheKey(link.shortCode()))).isFalse();

        HttpResult gone = click(link.shortCode(), CHROME_DESKTOP_UA, null);
        assertThat(gone.status()).isEqualTo(410);
        assertThat(gone.header("Content-Type")).contains("application/json");
        assertThat(gone.json().get("status").asInt()).isEqualTo(410);
        assertThat(gone.json().get("details").get("reason").asText()).isEqualTo("INACTIVE");
        assertThat(gone.json().get("path").asText()).isEqualTo("/" + link.shortCode());

        // The inactive state is cached as a short-lived tombstone (2 minutes).
        String tombstone = redisTemplate.opsForValue().get(urlCacheKey(link.shortCode()));
        assertThat(tombstone).contains("\"active\":false");
        assertThat(redisTemplate.getExpire(urlCacheKey(link.shortCode()))).isBetween(1L, 120L);

        // Re-enabling evicts the tombstone immediately.
        HttpResult reEnabled = updateLink(session, link.id(), "https://example.com/active", true, null, null);
        assertThat(reEnabled.status()).isEqualTo(200);
        assertThat(redisTemplate.hasKey(urlCacheKey(link.shortCode()))).isFalse();

        HttpResult restored = click(link.shortCode(), CHROME_DESKTOP_UA, null);
        assertThat(restored.status()).isEqualTo(302);
        assertThat(restored.header("Location")).isEqualTo("https://example.com/active");
    }

    @Test
    void expiredLinkReturns410WithReasonEvenWhenAlreadyCached() {
        AuthSession session = registerAndLogin("expired@example.com");
        HttpResult create = post("/api/urls", Map.of(
                "originalUrl", "https://example.com/temporary",
                "expiresAt", Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS).toString()),
                session.accessToken());
        assertThat(create.status()).isEqualTo(201);
        long id = create.json().get("id").asLong();
        String shortCode = create.json().get("shortCode").asText();

        assertThat(click(shortCode, CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        // TTL must be capped by the link expiry (never outlive the link).
        Long cachedTtl = redisTemplate.getExpire(urlCacheKey(shortCode));
        assertThat(cachedTtl).isBetween(1L, 3600L);

        // Simulate time passing: the cached entry still exists, but its expiresAt is in the past.
        redisTemplate.delete(urlCacheKey(shortCode));
        jdbcTemplate.update("UPDATE short_urls SET expires_at = now() - interval '1 minute' WHERE id = ?", id);

        HttpResult gone = click(shortCode, CHROME_DESKTOP_UA, null);
        assertThat(gone.status()).isEqualTo(410);
        assertThat(gone.json().get("details").get("reason").asText()).isEqualTo("EXPIRED");
    }

    @Test
    void deletedLinkIsEvictedAndReturns404() {
        AuthSession session = registerAndLogin("delete-redirect@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/deleted");
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        assertThat(redisTemplate.hasKey(urlCacheKey(link.shortCode()))).isTrue();

        assertThat(delete("/api/urls/" + link.id(), session.accessToken()).status()).isEqualTo(204);
        assertThat(redisTemplate.hasKey(urlCacheKey(link.shortCode()))).isFalse();

        HttpResult response = click(link.shortCode(), CHROME_DESKTOP_UA, null);
        assertThat(response.status()).isEqualTo(404);
        assertThat(response.json().get("message").asText()).isEqualTo("Short link not found");
        // Unknown links are negatively cached.
        assertThat(redisTemplate.opsForValue().get(urlCacheKey(link.shortCode()))).contains("\"found\":false");
    }

    @Test
    void unknownCodeIsNegativelyCachedWithShortTtl() {
        AuthSession session = registerAndLogin("negative@example.com");

        HttpResult first = click("missing1", CHROME_DESKTOP_UA, null);
        assertThat(first.status()).isEqualTo(404);
        assertThat(first.header("Content-Type")).contains("application/json");
        assertThat(first.json().get("status").asInt()).isEqualTo(404);

        String cached = redisTemplate.opsForValue().get("url:missing1");
        assertThat(cached).isEqualTo("{\"found\":false,\"id\":null,\"originalUrl\":null,\"active\":false,\"expiresAt\":null}");
        assertThat(redisTemplate.getExpire("url:missing1")).isBetween(1L, 30L);

        // Even if the code appears in PostgreSQL, the negative cache entry shields the database until it expires.
        jdbcTemplate.update("""
                INSERT INTO short_urls (user_id, original_url, short_code, active, total_clicks, created_at, updated_at)
                VALUES (?, 'https://example.com/inserted-later', 'missing1', true, 0, now(), now())
                """, session.userId());
        assertThat(click("missing1", CHROME_DESKTOP_UA, null).status()).isEqualTo(404);

        redisTemplate.delete("url:missing1");
        HttpResult afterEviction = click("missing1", CHROME_DESKTOP_UA, null);
        assertThat(afterEviction.status()).isEqualTo(302);
        assertThat(afterEviction.header("Location")).isEqualTo("https://example.com/inserted-later");
    }

    @Test
    void malformedAndReservedCodesReturn404WithoutCaching() {
        assertThat(get("/ab", null).status()).isEqualTo(404);
        assertThat(get("/this-code-is-way-too-long-to-be-valid-123", null).status()).isEqualTo(404);
        assertThat(get("/login", null).status()).isEqualTo(404);
        assertThat(get("/admin", null).status()).isEqualTo(404);
        assertThat(get("/has.dot", null).status()).isEqualTo(404);
        assertThat(redisTemplate.keys("url:*")).isEmpty();
    }

    @Test
    void linksWithExpiryCapTheCacheTtlToRemainingLifetime() {
        AuthSession session = registerAndLogin("short-ttl@example.com");
        HttpResult create = post("/api/urls", Map.of(
                "originalUrl", "https://example.com/short-lived",
                "expiresAt", Instant.now().plus(Duration.ofMinutes(10)).truncatedTo(ChronoUnit.SECONDS).toString()),
                session.accessToken());
        assertThat(create.status()).isEqualTo(201);
        String shortCode = create.json().get("shortCode").asText();

        assertThat(click(shortCode, CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        Long ttl = redisTemplate.getExpire(urlCacheKey(shortCode));
        assertThat(ttl).isBetween(1L, 601L);
    }
}
