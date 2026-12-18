package com.linkpulse.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.linkpulse.user.Role;
import com.linkpulse.user.User;
import com.linkpulse.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Base class for integration tests. Boots the full application on a random port and talks to it over real HTTP,
 * backed by a real PostgreSQL test database and Redis DB 15. State is wiped before every test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    public static final String DEFAULT_PASSWORD = "password123";
    public static final String CHROME_DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";
    public static final String SAFARI_IPHONE_UA =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1";
    public static final String CHROME_ANDROID_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36";
    public static final String FIREFOX_LINUX_UA =
            "Mozilla/5.0 (X11; Linux x86_64; rv:125.0) Gecko/20100101 Firefox/125.0";
    public static final String GOOGLEBOT_UA =
            "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)";

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected StringRedisTemplate redisTemplate;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    protected HttpClient httpClient;
    protected String baseUrl;

    @BeforeEach
    void resetState() {
        jdbcTemplate.execute("TRUNCATE TABLE click_events, daily_click_stats, short_urls, refresh_tokens, users RESTART IDENTITY CASCADE");
        try (RedisConnection connection = redisTemplate.getConnectionFactory().getConnection()) {
            connection.serverCommands().flushDb();
        }
        httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        baseUrl = "http://localhost:" + port;
    }

    // ---- HTTP helpers -------------------------------------------------------------------------------------

    protected HttpResult get(String path, String bearerToken, String... headerPairs) {
        return exchange("GET", path, null, bearerToken, headerPairs);
    }

    protected HttpResult post(String path, Object body, String bearerToken, String... headerPairs) {
        return exchange("POST", path, body, bearerToken, headerPairs);
    }

    protected HttpResult put(String path, Object body, String bearerToken) {
        return exchange("PUT", path, body, bearerToken);
    }

    protected HttpResult patch(String path, Object body, String bearerToken) {
        return exchange("PATCH", path, body, bearerToken);
    }

    protected HttpResult delete(String path, String bearerToken) {
        return exchange("DELETE", path, null, bearerToken);
    }

    private HttpResult exchange(String method, String path, Object body, String bearerToken, String... headerPairs) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(20));
        if (bearerToken != null) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        for (int i = 0; i + 1 < headerPairs.length; i += 2) {
            builder.header(headerPairs[i], headerPairs[i + 1]);
        }
        if (body != null) {
            builder.header("Content-Type", "application/json");
            try {
                builder.method(method, HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
            } catch (JsonProcessingException ex) {
                throw new UncheckedIOException(ex);
            }
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        try {
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new HttpResult(response.statusCode(), response.headers(), response.body());
        } catch (Exception ex) {
            throw new IllegalStateException("HTTP " + method + " " + path + " failed", ex);
        }
    }

    // ---- Domain helpers -----------------------------------------------------------------------------------

    protected record AuthSession(long userId, String email, String accessToken, String refreshToken) {
    }

    protected AuthSession registerAndLogin(String email) {
        HttpResult registered = post("/api/auth/register",
                Map.of("email", email, "password", DEFAULT_PASSWORD), null);
        assertThat(registered.status()).as("register %s: %s", email, registered.body()).isEqualTo(201);
        long userId = registered.json().get("id").asLong();

        HttpResult loggedIn = post("/api/auth/login",
                Map.of("email", email, "password", DEFAULT_PASSWORD), null);
        assertThat(loggedIn.status()).as("login %s: %s", email, loggedIn.body()).isEqualTo(200);
        return new AuthSession(
                userId,
                email,
                loggedIn.json().get("accessToken").asText(),
                loggedIn.json().get("refreshToken").asText()
        );
    }

    protected AuthSession createAdminAndLogin(String email) {
        User admin = userRepository.save(new User(email, passwordEncoder.encode(DEFAULT_PASSWORD), Role.ADMIN));
        HttpResult loggedIn = post("/api/auth/login", Map.of("email", email, "password", DEFAULT_PASSWORD), null);
        assertThat(loggedIn.status()).as("admin login: %s", loggedIn.body()).isEqualTo(200);
        return new AuthSession(admin.getId(), email,
                loggedIn.json().get("accessToken").asText(),
                loggedIn.json().get("refreshToken").asText());
    }

    protected HttpResult createLink(AuthSession session, String originalUrl) {
        return post("/api/urls", Map.of("originalUrl", originalUrl), session.accessToken());
    }

    protected HttpResult createLink(AuthSession session, String originalUrl, String customAlias) {
        return post("/api/urls", Map.of("originalUrl", originalUrl, "customAlias", customAlias), session.accessToken());
    }

    protected record CreatedLink(long id, String shortCode, String shortUrl) {
    }

    protected CreatedLink createLinkOk(AuthSession session, String originalUrl) {
        HttpResult result = createLink(session, originalUrl);
        assertThat(result.status()).as("create link: %s", result.body()).isEqualTo(201);
        return new CreatedLink(
                result.json().get("id").asLong(),
                result.json().get("shortCode").asText(),
                result.json().get("shortUrl").asText()
        );
    }

    protected HttpResult updateLink(AuthSession session, long linkId, String originalUrl, boolean active, String title, String expiresAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("originalUrl", originalUrl);
        body.put("title", title);
        body.put("expiresAt", expiresAt);
        body.put("active", active);
        return put("/api/urls/" + linkId, body, session.accessToken());
    }

    protected HttpResult click(String shortCode, String userAgent, String referer) {
        if (referer == null) {
            return get("/" + shortCode, null, "User-Agent", userAgent);
        }
        return get("/" + shortCode, null, "User-Agent", userAgent, "Referer", referer);
    }

    protected String urlCacheKey(String shortCode) {
        return "url:" + shortCode;
    }
}
