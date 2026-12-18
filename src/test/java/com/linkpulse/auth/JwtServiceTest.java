package com.linkpulse.auth;

import com.linkpulse.common.exception.InvalidTokenException;
import com.linkpulse.config.AppProperties;
import com.linkpulse.user.Role;
import com.linkpulse.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-that-is-long-enough-for-hs256-0123456789";
    private static final String OTHER_SECRET = "another-secret-that-is-also-long-enough-for-hs256-987654321";

    @Test
    void generatedTokenRoundTripsClaims() {
        JwtService jwtService = new JwtService(properties(SECRET, Duration.ofMinutes(15)));
        User user = user(42L, "alice@example.com", Role.ADMIN);

        String token = jwtService.generateAccessToken(user);
        JwtService.AccessTokenClaims claims = jwtService.parseAccessToken(token);

        assertThat(claims.userId()).isEqualTo(42L);
        assertThat(claims.email()).isEqualTo("alice@example.com");
        assertThat(claims.role()).isEqualTo(Role.ADMIN);
        assertThat(claims.expiresAt()).isAfter(java.time.Instant.now());
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() {
        JwtService issuer = new JwtService(properties(SECRET, Duration.ofMinutes(15)));
        JwtService verifier = new JwtService(properties(OTHER_SECRET, Duration.ofMinutes(15)));
        String token = issuer.generateAccessToken(user(1L, "bob@example.com", Role.USER));

        assertThatThrownBy(() -> verifier.parseAccessToken(token))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessage("Invalid or expired access token");
    }

    @Test
    void expiredTokenIsRejected() {
        JwtService jwtService = new JwtService(properties(SECRET, Duration.ofSeconds(-5)));
        String token = jwtService.generateAccessToken(user(1L, "bob@example.com", Role.USER));

        assertThatThrownBy(() -> jwtService.parseAccessToken(token))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void tamperedOrMalformedTokensAreRejected() {
        JwtService jwtService = new JwtService(properties(SECRET, Duration.ofMinutes(15)));
        String token = jwtService.generateAccessToken(user(1L, "bob@example.com", Role.USER));

        assertThatThrownBy(() -> jwtService.parseAccessToken(token + "x")).isInstanceOf(InvalidTokenException.class);
        assertThatThrownBy(() -> jwtService.parseAccessToken("not-a-jwt")).isInstanceOf(InvalidTokenException.class);
        assertThatThrownBy(() -> jwtService.parseAccessToken("")).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void weakSecretIsRefusedAtStartup() {
        assertThatThrownBy(() -> new JwtService(properties("too-short", Duration.ofMinutes(15))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
    }

    private static AppProperties properties(String secret, Duration accessTtl) {
        AppProperties properties = new AppProperties();
        properties.getSecurity().getJwt().setSecret(secret);
        properties.getSecurity().getJwt().setAccessTtl(accessTtl);
        return properties;
    }

    private static User user(Long id, String email, Role role) {
        User user = new User(email, "hash", role);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
