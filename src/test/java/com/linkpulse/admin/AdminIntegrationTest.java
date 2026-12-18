package com.linkpulse.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.linkpulse.support.AbstractIntegrationTest;
import com.linkpulse.support.HttpResult;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AdminIntegrationTest extends AbstractIntegrationTest {

    @Test
    void adminEndpointsRequireAdminRole() {
        AuthSession user = registerAndLogin("not-admin@example.com");

        for (String path : new String[]{"/api/admin/users", "/api/admin/urls", "/api/admin/stats"}) {
            HttpResult anonymous = get(path, null);
            assertThat(anonymous.status()).as("anonymous %s", path).isEqualTo(401);

            HttpResult forbidden = get(path, user.accessToken());
            assertThat(forbidden.status()).as("user %s", path).isEqualTo(403);
            assertThat(forbidden.json().get("status").asInt()).isEqualTo(403);
            assertThat(forbidden.json().get("error").asText()).isEqualTo("Forbidden");
            assertThat(forbidden.json().get("path").asText()).isEqualTo(path);
        }

        HttpResult patch = patch("/api/admin/users/" + user.userId() + "/status", Map.of("enabled", false), user.accessToken());
        assertThat(patch.status()).isEqualTo(403);
    }

    @Test
    void listUsersIsPaginatedAndDisablingUserBlocksAccessAndRevokesSessions() {
        AuthSession alice = registerAndLogin("alice-adminview@example.com");
        AuthSession bob = registerAndLogin("bob-adminview@example.com");
        AuthSession admin = createAdminAndLogin("admin-users@example.com");

        HttpResult users = get("/api/admin/users?page=0&size=2", admin.accessToken());
        assertThat(users.status()).isEqualTo(200);
        JsonNode page = users.json();
        assertThat(page.get("content")).hasSize(2);
        assertThat(page.get("totalElements").asLong()).isEqualTo(3L);
        assertThat(page.get("totalPages").asInt()).isEqualTo(2);
        assertThat(page.get("page").asInt()).isZero();
        assertThat(page.get("size").asInt()).isEqualTo(2);
        // Newest first.
        JsonNode first = page.get("content").get(0);
        assertThat(first.get("email").asText()).isEqualTo("admin-users@example.com");
        assertThat(first.get("role").asText()).isEqualTo("ADMIN");
        assertThat(first.has("passwordHash")).isFalse();

        HttpResult page2 = get("/api/admin/users?page=1&size=2", admin.accessToken());
        assertThat(page2.json().get("content")).hasSize(1);
        assertThat(page2.json().get("last").asBoolean()).isTrue();

        // Disable Bob.
        HttpResult disabled = patch("/api/admin/users/" + bob.userId() + "/status",
                Map.of("enabled", false), admin.accessToken());
        assertThat(disabled.status()).isEqualTo(200);
        assertThat(disabled.json().get("enabled").asBoolean()).isFalse();

        // Existing access token stops working immediately (filter reloads the user row)...
        HttpResult me = get("/api/users/me", bob.accessToken());
        assertThat(me.status()).isEqualTo(401);
        assertThat(me.json().get("message").asText()).isEqualTo("Account is disabled");
        // ...refresh tokens were revoked, so refreshing fails...
        HttpResult refresh = post("/api/auth/refresh", Map.of("refreshToken", bob.refreshToken()), null);
        assertThat(refresh.status()).isIn(401, 403);
        // ...and login is refused.
        HttpResult login = post("/api/auth/login", Map.of("email", bob.email(), "password", DEFAULT_PASSWORD), null);
        assertThat(login.status()).isEqualTo(403);

        // Alice is unaffected.
        assertThat(get("/api/users/me", alice.accessToken()).status()).isEqualTo(200);

        // Re-enable Bob: he can log in again.
        HttpResult enabled = patch("/api/admin/users/" + bob.userId() + "/status",
                Map.of("enabled", true), admin.accessToken());
        assertThat(enabled.status()).isEqualTo(200);
        assertThat(enabled.json().get("enabled").asBoolean()).isTrue();
        HttpResult bobLogin = post("/api/auth/login", Map.of("email", bob.email(), "password", DEFAULT_PASSWORD), null);
        assertThat(bobLogin.status()).isEqualTo(200);

        // Giving the same state again is an idempotent no-op.
        HttpResult again = patch("/api/admin/users/" + bob.userId() + "/status",
                Map.of("enabled", true), admin.accessToken());
        assertThat(again.status()).isEqualTo(200);

        // Admins cannot lock themselves out; unknown users are 404; body is validated.
        HttpResult self = patch("/api/admin/users/" + admin.userId() + "/status",
                Map.of("enabled", false), admin.accessToken());
        assertThat(self.status()).isEqualTo(400);
        assertThat(self.json().get("message").asText()).contains("your own account");
        assertThat(patch("/api/admin/users/999999/status", Map.of("enabled", false), admin.accessToken()).status())
                .isEqualTo(404);
        assertThat(patch("/api/admin/users/" + bob.userId() + "/status", Map.of(), admin.accessToken()).status())
                .isEqualTo(400);
    }

    @Test
    void listUrlsIncludesOwnersAndAdminCanDisableAbusiveLinksImmediately() {
        AuthSession alice = registerAndLogin("alice-links@example.com");
        AuthSession bob = registerAndLogin("bob-links@example.com");
        AuthSession admin = createAdminAndLogin("admin-links@example.com");
        CreatedLink aliceLink = createLinkOk(alice, "https://example.com/alice-link");
        CreatedLink bobLink = createLinkOk(bob, "https://phishing.example.com/evil");
        assertThat(click(bobLink.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        assertThat(redisTemplate.hasKey(urlCacheKey(bobLink.shortCode()))).isTrue();

        HttpResult urls = get("/api/admin/urls?page=0&size=10", admin.accessToken());
        assertThat(urls.status()).isEqualTo(200);
        JsonNode content = urls.json().get("content");
        assertThat(urls.json().get("totalElements").asLong()).isEqualTo(2L);
        assertThat(content).hasSize(2);
        assertThat(content.get(0).get("id").asLong()).isEqualTo(bobLink.id());
        assertThat(content.get(0).get("ownerEmail").asText()).isEqualTo("bob-links@example.com");
        assertThat(content.get(0).get("ownerId").asLong()).isEqualTo(bob.userId());
        assertThat(content.get(0).get("totalClicks").asLong()).isEqualTo(1L);
        assertThat(content.get(1).get("id").asLong()).isEqualTo(aliceLink.id());
        assertThat(content.get(1).get("ownerEmail").asText()).isEqualTo("alice-links@example.com");

        // Admin blocks Bob's abusive link: redirect cache is evicted and analytics version bumped after commit.
        HttpResult blocked = patch("/api/admin/urls/" + bobLink.id() + "/status",
                Map.of("active", false), admin.accessToken());
        assertThat(blocked.status()).isEqualTo(200);
        assertThat(blocked.json().get("active").asBoolean()).isFalse();
        assertThat(blocked.json().get("ownerEmail").asText()).isEqualTo("bob-links@example.com");
        assertThat(redisTemplate.hasKey(urlCacheKey(bobLink.shortCode()))).isFalse();
        assertThat(redisTemplate.opsForValue().get("analytics:user:" + bob.userId() + ":version")).isEqualTo("1");

        HttpResult gone = click(bobLink.shortCode(), CHROME_DESKTOP_UA, null);
        assertThat(gone.status()).isEqualTo(410);
        assertThat(gone.json().get("details").get("reason").asText()).isEqualTo("INACTIVE");

        // Alice's link still works.
        HttpResult aliceRedirect = click(aliceLink.shortCode(), CHROME_DESKTOP_UA, null);
        assertThat(aliceRedirect.status()).isEqualTo(302);
        assertThat(aliceRedirect.header("Location")).isEqualTo("https://example.com/alice-link");

        // Re-enabling restores the redirect.
        HttpResult restored = patch("/api/admin/urls/" + bobLink.id() + "/status",
                Map.of("active", true), admin.accessToken());
        assertThat(restored.status()).isEqualTo(200);
        HttpResult back = click(bobLink.shortCode(), CHROME_DESKTOP_UA, null);
        assertThat(back.status()).isEqualTo(302);
        assertThat(back.header("Location")).isEqualTo("https://phishing.example.com/evil");

        assertThat(patch("/api/admin/urls/999999/status", Map.of("active", false), admin.accessToken()).status())
                .isEqualTo(404);
        assertThat(patch("/api/admin/urls/" + bobLink.id() + "/status", Map.of(), admin.accessToken()).status())
                .isEqualTo(400);
    }

    @Test
    void statsExposeDatabaseTotalsCacheEffectivenessPipelineHealthAndRedisInfo() {
        AuthSession alice = registerAndLogin("alice-stats@example.com");
        AuthSession bob = registerAndLogin("bob-stats@example.com");
        AuthSession admin = createAdminAndLogin("admin-stats@example.com");

        CreatedLink first = createLinkOk(alice, "https://example.com/stats-1");
        CreatedLink second = createLinkOk(bob, "https://example.com/stats-2");

        // First redirect misses cache; next two hit it. Generate 3 clicks for link 1 and 1 for link 2.
        assertThat(click(first.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        assertThat(click(first.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        assertThat(click(first.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        assertThat(click(second.shortCode(), SAFARI_IPHONE_UA, null).status()).isEqualTo(302);

        HttpResult response = get("/api/admin/stats", admin.accessToken());
        assertThat(response.status()).isEqualTo(200);
        JsonNode stats = response.json();

        assertThat(stats.get("totalUsers").asLong()).isEqualTo(3L);
        assertThat(stats.get("enabledUsers").asLong()).isEqualTo(3L);
        assertThat(stats.get("totalLinks").asLong()).isEqualTo(2L);
        assertThat(stats.get("activeLinks").asLong()).isEqualTo(2L);
        assertThat(stats.get("totalClicks").asLong()).isEqualTo(4L);
        assertThat(stats.get("clicksToday").asLong()).isEqualTo(4L);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM daily_click_stats WHERE day = ?",
                Long.class, LocalDate.now(ZoneOffset.UTC))).isEqualTo(2L);

        JsonNode redirectCache = stats.get("redirectCache");
        assertThat(redirectCache.get("enabled").asBoolean()).isTrue();
        assertThat(redirectCache.get("hits").asLong()).isGreaterThanOrEqualTo(2L);
        assertThat(redirectCache.get("misses").asLong()).isGreaterThanOrEqualTo(2L);
        assertThat(redirectCache.get("dbLoads").asLong()).isGreaterThanOrEqualTo(2L);
        assertThat(redirectCache.get("hitRatio").asDouble()).isBetween(0.0, 1.0);
        assertThat(redirectCache.get("stampedeWaits").asLong()).isGreaterThanOrEqualTo(0L);
        assertThat(redirectCache.get("stampedeFallbacks").asLong()).isGreaterThanOrEqualTo(0L);
        assertThat(redirectCache.get("cacheErrors").asLong()).isZero();

        JsonNode analyticsCache = stats.get("analyticsCache");
        assertThat(analyticsCache.has("hits")).isTrue();
        assertThat(analyticsCache.has("misses")).isTrue();
        assertThat(analyticsCache.has("hitRatio")).isTrue();

        JsonNode pipeline = stats.get("clickPipeline");
        assertThat(pipeline.get("asyncEnabled").asBoolean()).isFalse(); // test profile runs clicks synchronously
        assertThat(pipeline.get("recorded").asLong()).isGreaterThanOrEqualTo(4L);
        assertThat(pipeline.get("dropped").asLong()).isZero();
        assertThat(pipeline.get("failed").asLong()).isZero();

        JsonNode rateLimiter = stats.get("rateLimiter");
        assertThat(rateLimiter.has("rejected")).isTrue();
        assertThat(rateLimiter.has("failOpen")).isTrue();

        JsonNode redis = stats.get("redis");
        assertThat(redis.get("usedMemoryHuman").asText()).isNotBlank();
        assertThat(redis.get("connectedClients").asLong()).isPositive();
        assertThat(redis.get("uptimeSeconds").asLong()).isPositive();

        JsonNode topLinks = stats.get("topLinks");
        assertThat(topLinks).hasSize(2);
        assertThat(topLinks.get(0).get("id").asLong()).isEqualTo(first.id());
        assertThat(topLinks.get(0).get("clicks").asLong()).isEqualTo(3L);
        assertThat(topLinks.get(1).get("id").asLong()).isEqualTo(second.id());
        assertThat(topLinks.get(1).get("clicks").asLong()).isEqualTo(1L);
    }
}
