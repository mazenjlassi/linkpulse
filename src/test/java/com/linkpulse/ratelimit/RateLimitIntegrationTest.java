package com.linkpulse.ratelimit;

import com.linkpulse.support.AbstractIntegrationTest;
import com.linkpulse.support.HttpResult;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Dedicated context with a tiny token bucket (capacity 3, effectively no refill) so the 429 path is deterministic.
 */
@TestPropertySource(properties = {
        "linkpulse.rate-limit.url-create.capacity=3",
        "linkpulse.rate-limit.url-create.refill-per-minute=0.001"
})
class RateLimitIntegrationTest extends AbstractIntegrationTest {

    @Test
    void fourthCreationWithinBurstIsRejectedWith429AndRetryAfter() {
        AuthSession session = registerAndLogin("limited@example.com");

        for (int i = 1; i <= 3; i++) {
            HttpResult created = createLink(session, "https://example.com/limited/" + i);
            assertThat(created.status()).as("request %d should pass", i).isEqualTo(201);
        }

        HttpResult rejected = createLink(session, "https://example.com/limited/4");
        assertThat(rejected.status()).isEqualTo(429);
        assertThat(rejected.header("Content-Type")).contains("application/json");
        String retryAfter = rejected.header("Retry-After");
        assertThat(retryAfter).isNotNull();
        assertThat(Long.parseLong(retryAfter)).isPositive();
        assertThat(rejected.json().get("status").asInt()).isEqualTo(429);
        assertThat(rejected.json().get("error").asText()).isEqualTo("Too Many Requests");
        assertThat(rejected.json().get("path").asText()).isEqualTo("/api/urls");
        assertThat(rejected.json().get("details").get("retryAfterSeconds").asText()).isEqualTo(retryAfter);

        // Rejected requests never reach the database.
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM short_urls WHERE user_id = ?",
                Long.class, session.userId())).isEqualTo(3L);

        String bucketKey = "rl:url-create:" + session.userId();
        assertThat(redisTemplate.hasKey(bucketKey)).isTrue();
        assertThat(redisTemplate.opsForHash().entries(bucketKey)).containsKeys("tokens", "ts");
        assertThat(redisTemplate.getExpire(bucketKey)).isPositive();

        // Buckets are per user: another account still has its full burst.
        AuthSession other = registerAndLogin("unlimited@example.com");
        assertThat(createLink(other, "https://example.com/other/1").status()).isEqualTo(201);
    }

    @Test
    void invalidRequestsStillConsumeTokensBecauseTheLimiterRunsFirst() {
        AuthSession session = registerAndLogin("invalid-burst@example.com");
        assertThat(createLink(session, "javascript:alert(1)").status()).isEqualTo(400);
        assertThat(createLink(session, "not a url").status()).isEqualTo(400);
        assertThat(createLink(session, "https://example.com/ok").status()).isEqualTo(201);

        HttpResult rejected = createLink(session, "https://example.com/over-limit");
        assertThat(rejected.status()).isEqualTo(429);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM short_urls WHERE user_id = ?",
                Long.class, session.userId())).isEqualTo(1L);
    }
}
