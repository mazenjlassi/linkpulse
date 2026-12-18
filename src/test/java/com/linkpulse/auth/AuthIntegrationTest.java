package com.linkpulse.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.linkpulse.support.AbstractIntegrationTest;
import com.linkpulse.support.HttpResult;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuthIntegrationTest extends AbstractIntegrationTest {

    @Test
    void registerLoginAndProfileFlow() {
        HttpResult register = post("/api/auth/register",
                Map.of("email", "Alice@Example.com", "password", DEFAULT_PASSWORD), null);
        assertThat(register.status()).isEqualTo(201);
        JsonNode registered = register.json();
        long userId = registered.get("id").asLong();
        assertThat(userId).isPositive();
        assertThat(registered.get("email").asText()).isEqualTo("alice@example.com");
        assertThat(registered.get("role").asText()).isEqualTo("USER");
        assertThat(registered.get("enabled").asBoolean()).isTrue();
        assertThat(registered.get("createdAt").asText()).isNotBlank();
        assertThat(register.body()).doesNotContain("passwordHash");

        HttpResult duplicate = post("/api/auth/register",
                Map.of("email", "alice@example.com", "password", DEFAULT_PASSWORD), null);
        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.json().get("status").asInt()).isEqualTo(409);
        assertThat(duplicate.json().get("path").asText()).isEqualTo("/api/auth/register");

        HttpResult wrongPassword = post("/api/auth/login",
                Map.of("email", "alice@example.com", "password", "wrong-password"), null);
        assertThat(wrongPassword.status()).isEqualTo(401);
        assertThat(wrongPassword.json().get("message").asText()).isEqualTo("Invalid email or password");

        HttpResult login = post("/api/auth/login",
                Map.of("email", "ALICE@example.com", "password", DEFAULT_PASSWORD), null);
        assertThat(login.status()).isEqualTo(200);
        JsonNode tokens = login.json();
        assertThat(tokens.get("accessToken").asText()).isNotBlank();
        assertThat(tokens.get("refreshToken").asText()).isNotBlank();
        assertThat(tokens.get("tokenType").asText()).isEqualTo("Bearer");
        assertThat(tokens.get("expiresIn").asLong()).isEqualTo(900);

        HttpResult me = get("/api/users/me", tokens.get("accessToken").asText());
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.json().get("id").asLong()).isEqualTo(userId);
        assertThat(me.json().get("email").asText()).isEqualTo("alice@example.com");
    }

    @Test
    void registerAndLoginRequestsAreValidated() {
        HttpResult badEmail = post("/api/auth/register", Map.of("email", "not-an-email", "password", "short"), null);
        assertThat(badEmail.status()).isEqualTo(400);
        assertThat(badEmail.json().get("error").asText()).isEqualTo("Bad Request");
        assertThat(badEmail.json().get("details").get("email")).isNotNull();
        assertThat(badEmail.json().get("details").get("password")).isNotNull();

        HttpResult blankLogin = post("/api/auth/login", Map.of("email", "", "password", ""), null);
        assertThat(blankLogin.status()).isEqualTo(400);

        HttpResult malformed = post("/api/auth/login", "not-json", null);
        assertThat(malformed.status()).isEqualTo(400);
    }

    @Test
    void refreshTokensRotateAndReuseRevokesAllSessions() {
        AuthSession session = registerAndLogin("rotate@example.com");

        HttpResult rotated = post("/api/auth/refresh", Map.of("refreshToken", session.refreshToken()), null);
        assertThat(rotated.status()).isEqualTo(200);
        String newAccess = rotated.json().get("accessToken").asText();
        String newRefresh = rotated.json().get("refreshToken").asText();
        assertThat(newRefresh).isNotEqualTo(session.refreshToken());
        assertThat(newAccess).isNotBlank();

        // The new token works...
        assertThat(get("/api/users/me", newAccess).status()).isEqualTo(200);
        assertThat(post("/api/auth/refresh", Map.of("refreshToken", newRefresh), null).status()).isEqualTo(200);

        // ...but reusing the very first (already rotated) token is treated as theft and revokes every session.
        HttpResult reuse = post("/api/auth/refresh", Map.of("refreshToken", session.refreshToken()), null);
        assertThat(reuse.status()).isEqualTo(401);
        assertThat(reuse.json().get("message").asText()).contains("revoked");

        HttpResult afterReuse = post("/api/auth/refresh", Map.of("refreshToken", newRefresh), null);
        assertThat(afterReuse.status()).isEqualTo(401);
    }

    @Test
    void logoutRevokesRefreshTokenAndUnknownTokenIsRejected() {
        AuthSession session = registerAndLogin("logout@example.com");

        HttpResult logout = post("/api/auth/logout", Map.of("refreshToken", session.refreshToken()), null);
        assertThat(logout.status()).isEqualTo(204);

        assertThat(post("/api/auth/refresh", Map.of("refreshToken", session.refreshToken()), null).status())
                .isEqualTo(401);
        assertThat(post("/api/auth/refresh", Map.of("refreshToken", "completely-unknown"), null).status())
                .isEqualTo(401);
        // Logout itself is idempotent.
        assertThat(post("/api/auth/logout", Map.of("refreshToken", "unknown"), null).status()).isEqualTo(204);
    }

    @Test
    void protectedEndpointsRequireValidBearerTokenAndReturnJsonErrors() {
        HttpResult anonymous = get("/api/users/me", null);
        assertThat(anonymous.status()).isEqualTo(401);
        assertThat(anonymous.header("Content-Type")).contains("application/json");
        assertThat(anonymous.json().get("status").asInt()).isEqualTo(401);
        assertThat(anonymous.json().get("error").asText()).isEqualTo("Unauthorized");
        assertThat(anonymous.json().get("path").asText()).isEqualTo("/api/users/me");
        assertThat(anonymous.json().get("timestamp").asText()).isNotBlank();

        HttpResult garbage = get("/api/users/me", "not-a-jwt");
        assertThat(garbage.status()).isEqualTo(401);
        assertThat(garbage.json().get("message").asText()).isEqualTo("Invalid or expired access token");

        HttpResult unknownUserToken = get("/api/users/me", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.invalid");
        assertThat(unknownUserToken.status()).isEqualTo(401);
    }

    @Test
    void disabledAccountIsBlockedImmediatelyForAccessAndRefreshTokens() {
        AuthSession session = registerAndLogin("disabled@example.com");
        jdbcTemplate.update("UPDATE users SET enabled = false WHERE id = ?", session.userId());

        HttpResult withAccessToken = get("/api/users/me", session.accessToken());
        assertThat(withAccessToken.status()).isEqualTo(401);
        assertThat(withAccessToken.json().get("message").asText()).isEqualTo("Account is disabled");

        HttpResult login = post("/api/auth/login",
                Map.of("email", session.email(), "password", DEFAULT_PASSWORD), null);
        assertThat(login.status()).isEqualTo(403);
        assertThat(login.json().get("message").asText()).isEqualTo("Account is disabled");

        HttpResult refresh = post("/api/auth/refresh", Map.of("refreshToken", session.refreshToken()), null);
        assertThat(refresh.status()).isEqualTo(403);
    }
}
