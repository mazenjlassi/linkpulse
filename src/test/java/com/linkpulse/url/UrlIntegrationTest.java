package com.linkpulse.url;

import com.fasterxml.jackson.databind.JsonNode;
import com.linkpulse.support.AbstractIntegrationTest;
import com.linkpulse.support.HttpResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class UrlIntegrationTest extends AbstractIntegrationTest {

    @Test
    void createGeneratesRandomBase62CodeAndBuildsPublicShortUrl() {
        AuthSession session = registerAndLogin("creator@example.com");

        HttpResult result = post("/api/urls",
                Map.of("originalUrl", "  https://example.com/articles/backend?x=1  ", "title", "  Backend article  "),
                session.accessToken());

        assertThat(result.status()).isEqualTo(201);
        JsonNode body = result.json();
        assertThat(body.get("id").asLong()).isPositive();
        assertThat(body.get("shortCode").asText()).matches("^[0-9A-Za-z]{6}$");
        assertThat(body.get("shortUrl").asText()).isEqualTo("http://short.test/" + body.get("shortCode").asText());
        assertThat(body.get("originalUrl").asText()).isEqualTo("https://example.com/articles/backend?x=1");
        assertThat(body.get("title").asText()).isEqualTo("Backend article");
        assertThat(body.get("active").asBoolean()).isTrue();
        assertThat(body.get("expired").asBoolean()).isFalse();
        assertThat(body.get("totalClicks").asLong()).isZero();
        assertThat(body.get("createdAt").asText()).isNotBlank();
        assertThat(body.get("updatedAt").asText()).isNotBlank();
        assertThat(body.get("expiresAt").isNull()).isTrue();
    }

    @Test
    void createSupportsCustomAliasTitleAndFutureExpiry() {
        AuthSession session = registerAndLogin("alias@example.com");
        Instant expiresAt = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("originalUrl", "https://example.org/landing");
        request.put("customAlias", "spring_boot-2026");
        request.put("title", "Launch page");
        request.put("expiresAt", expiresAt.toString());

        HttpResult result = post("/api/urls", request, session.accessToken());
        assertThat(result.status()).isEqualTo(201);
        assertThat(result.json().get("shortCode").asText()).isEqualTo("spring_boot-2026");
        assertThat(result.json().get("shortUrl").asText()).isEqualTo("http://short.test/spring_boot-2026");
        assertThat(Instant.parse(result.json().get("expiresAt").asText())).isEqualTo(expiresAt);
        assertThat(result.json().get("expired").asBoolean()).isFalse();
    }

    @Test
    void duplicateReservedAndInvalidAliasesAndDestinationsAreRejected() {
        AuthSession session = registerAndLogin("valid@example.com");
        assertThat(createLink(session, "https://example.com/one", "taken-alias").status()).isEqualTo(201);

        HttpResult duplicate = createLink(session, "https://example.com/two", "taken-alias");
        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.json().get("message").asText()).contains("already in use");

        HttpResult reserved = createLink(session, "https://example.com/three", "API");
        assertThat(reserved.status()).isEqualTo(400);
        assertThat(reserved.json().get("message").asText()).contains("reserved");

        HttpResult badPattern = createLink(session, "https://example.com/four", "no!");
        assertThat(badPattern.status()).isEqualTo(400);
        assertThat(badPattern.json().get("details").get("customAlias")).isNotNull();

        HttpResult tooShort = createLink(session, "https://example.com/five", "ab");
        assertThat(tooShort.status()).isEqualTo(400);

        assertThat(createLink(session, "javascript:alert(1)").status()).isEqualTo(400);
        assertThat(createLink(session, "ftp://example.com/file").status()).isEqualTo(400);
        assertThat(createLink(session, "not a url").status()).isEqualTo(400);

        HttpResult pastExpiry = post("/api/urls",
                Map.of("originalUrl", "https://example.com", "expiresAt", Instant.now().minusSeconds(60).toString()),
                session.accessToken());
        assertThat(pastExpiry.status()).isEqualTo(400);

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM short_urls", Long.class)).isEqualTo(1L);
    }

    @Test
    void listIsPaginatedNewestFirstAndCanFilterByActive() {
        AuthSession session = registerAndLogin("lister@example.com");
        long first = createLinkOk(session, "https://example.com/1").id();
        long second = createLinkOk(session, "https://example.com/2").id();
        long third = createLinkOk(session, "https://example.com/3").id();

        HttpResult page0 = get("/api/urls?page=0&size=2", session.accessToken());
        assertThat(page0.status()).isEqualTo(200);
        assertThat(page0.json().get("content")).hasSize(2);
        assertThat(page0.json().get("page").asInt()).isZero();
        assertThat(page0.json().get("size").asInt()).isEqualTo(2);
        assertThat(page0.json().get("totalElements").asLong()).isEqualTo(3);
        assertThat(page0.json().get("totalPages").asInt()).isEqualTo(2);
        assertThat(page0.json().get("last").asBoolean()).isFalse();
        assertThat(page0.json().get("content").get(0).get("id").asLong()).isEqualTo(third);
        assertThat(page0.json().get("content").get(1).get("id").asLong()).isEqualTo(second);

        HttpResult page1 = get("/api/urls?page=1&size=2", session.accessToken());
        assertThat(page1.json().get("content")).hasSize(1);
        assertThat(page1.json().get("last").asBoolean()).isTrue();
        assertThat(page1.json().get("content").get(0).get("id").asLong()).isEqualTo(first);

        // Page/size are clamped instead of failing.
        HttpResult clamped = get("/api/urls?page=-3&size=9999", session.accessToken());
        assertThat(clamped.status()).isEqualTo(200);
        assertThat(clamped.json().get("page").asInt()).isZero();
        assertThat(clamped.json().get("size").asInt()).isEqualTo(100);

        // Disable link #2 and filter.
        HttpResult disable = updateLink(session, second, "https://example.com/2", false, null, null);
        assertThat(disable.status()).isEqualTo(200);

        HttpResult inactive = get("/api/urls?active=false", session.accessToken());
        assertThat(inactive.json().get("totalElements").asLong()).isEqualTo(1);
        assertThat(inactive.json().get("content").get(0).get("id").asLong()).isEqualTo(second);
        assertThat(inactive.json().get("content").get(0).get("active").asBoolean()).isFalse();

        HttpResult active = get("/api/urls?active=true", session.accessToken());
        assertThat(active.json().get("totalElements").asLong()).isEqualTo(2);
    }

    @Test
    void updateAndDeleteLifecycle() {
        AuthSession session = registerAndLogin("lifecycle@example.com");
        CreatedLink created = createLinkOk(session, "https://example.com/before");
        assertThat(createLink(session, "https://example.com/before").status()).isEqualTo(201);

        HttpResult fetched = get("/api/urls/" + created.id(), session.accessToken());
        assertThat(fetched.status()).isEqualTo(200);
        assertThat(fetched.json().get("shortCode").asText()).isEqualTo(created.shortCode());

        HttpResult updated = updateLink(session, created.id(), "https://example.com/after", true, "Renamed", null);
        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.json().get("originalUrl").asText()).isEqualTo("https://example.com/after");
        assertThat(updated.json().get("title").asText()).isEqualTo("Renamed");
        assertThat(updated.json().get("shortCode").asText()).isEqualTo(created.shortCode());

        HttpResult badUpdate = updateLink(session, created.id(), "javascript:alert(1)", true, null, null);
        assertThat(badUpdate.status()).isEqualTo(400);
        HttpResult missingActive = put("/api/urls/" + created.id(),
                Map.of("originalUrl", "https://example.com/x"), session.accessToken());
        assertThat(missingActive.status()).isEqualTo(400);

        assertThat(delete("/api/urls/" + created.id(), session.accessToken()).status()).isEqualTo(204);
        assertThat(get("/api/urls/" + created.id(), session.accessToken()).status()).isEqualTo(404);
        assertThat(delete("/api/urls/" + created.id(), session.accessToken()).status()).isEqualTo(404);
        assertThat(get("/api/urls/not-a-number", session.accessToken()).status()).isEqualTo(400);
    }

    @Test
    void usersCannotReadUpdateOrDeleteEachOthersLinks() {
        AuthSession alice = registerAndLogin("alice-own@example.com");
        AuthSession bob = registerAndLogin("bob-own@example.com");
        CreatedLink aliceLink = createLinkOk(alice, "https://example.com/alice");

        assertThat(get("/api/urls/" + aliceLink.id(), bob.accessToken()).status()).isEqualTo(404);
        assertThat(updateLink(bob, aliceLink.id(), "https://evil.example.com", true, null, null).status()).isEqualTo(404);
        assertThat(delete("/api/urls/" + aliceLink.id(), bob.accessToken()).status()).isEqualTo(404);
        assertThat(get("/api/urls", bob.accessToken()).json().get("totalElements").asLong()).isZero();

        // Alice's link is untouched.
        HttpResult stillThere = get("/api/urls/" + aliceLink.id(), alice.accessToken());
        assertThat(stillThere.status()).isEqualTo(200);
        assertThat(stillThere.json().get("originalUrl").asText()).isEqualTo("https://example.com/alice");
    }

    @Test
    void urlEndpointsRequireAuthentication() {
        assertThat(get("/api/urls", null).status()).isEqualTo(401);
        assertThat(post("/api/urls", Map.of("originalUrl", "https://example.com"), null).status()).isEqualTo(401);
        assertThat(get("/api/urls/1", null).status()).isEqualTo(401);
        assertThat(delete("/api/urls/1", null).status()).isEqualTo(401);
    }
}
