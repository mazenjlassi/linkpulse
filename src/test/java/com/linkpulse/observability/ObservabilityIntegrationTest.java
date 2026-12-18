package com.linkpulse.observability;

import com.linkpulse.support.AbstractIntegrationTest;
import com.linkpulse.support.HttpResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ObservabilityIntegrationTest extends AbstractIntegrationTest {

    @Test
    void healthProbesArePublic() {
        HttpResult health = get("/actuator/health", null);
        assertThat(health.status()).isEqualTo(200);
        assertThat(health.json().get("status").asText()).isEqualTo("UP");

        assertThat(get("/actuator/health/liveness", null).status()).isEqualTo(200);
        assertThat(get("/actuator/health/readiness", null).status()).isEqualTo(200);
    }

    @Test
    void prometheusEndpointExposesCustomLinkPulseMetrics() {
        AuthSession session = registerAndLogin("metrics@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/metrics");
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        assertThat(click(link.shortCode(), CHROME_DESKTOP_UA, null).status()).isEqualTo(302);
        assertThat(get("/api/analytics/" + link.id(), session.accessToken()).status()).isEqualTo(200);
        assertThat(get("/api/analytics/" + link.id(), session.accessToken()).status()).isEqualTo(200);

        HttpResult metrics = get("/actuator/prometheus", null);
        assertThat(metrics.status()).isEqualTo(200);
        String body = metrics.body();
        assertThat(body).contains("linkpulse_cache_redirect_hits_total");
        assertThat(body).contains("linkpulse_cache_redirect_misses_total");
        assertThat(body).contains("linkpulse_cache_redirect_hit_ratio");
        assertThat(body).contains("linkpulse_redirect_db_loads_total");
        assertThat(body).contains("linkpulse_cache_analytics_hits_total");
        assertThat(body).contains("linkpulse_cache_analytics_misses_total");
        assertThat(body).contains("linkpulse_clicks_recorded_total");
        assertThat(body).contains("linkpulse_clicks_failed_total");
        assertThat(body).contains("linkpulse_clicks_dropped_total");
        assertThat(body).contains("linkpulse_rate_limit_rejected_total");
        assertThat(body).contains("jvm_memory_used_bytes");
        assertThat(body).contains("http_server_requests_seconds");
    }

    @Test
    void openApiDocsAndSwaggerAreReachableWithoutAuthentication() {
        HttpResult docs = get("/v3/api-docs", null);
        assertThat(docs.status()).isEqualTo(200);
        assertThat(docs.json().get("openapi").asText()).startsWith("3.");
        assertThat(docs.json().get("info").get("title").asText()).isEqualTo("LinkPulse API");
        assertThat(docs.json().get("components").get("securitySchemes").has("bearerAuth")).isTrue();
        assertThat(docs.json().get("paths").has("/api/urls")).isTrue();
        assertThat(docs.json().get("paths").has("/api/auth/login")).isTrue();
        assertThat(docs.json().get("paths").has("/api/admin/stats")).isTrue();
        assertThat(docs.json().get("paths").has("/api/analytics/dashboard")).isTrue();
        assertThat(docs.json().get("paths").has("/{shortCode}")).isTrue();

        HttpResult swagger = get("/swagger-ui/index.html", null);
        assertThat(swagger.status()).isEqualTo(200);
    }

    @Test
    void unknownApiPathsReturnJsonErrors() {
        AuthSession session = registerAndLogin("unknown-api@example.com");

        HttpResult anonymous = get("/api/does-not-exist", null);
        assertThat(anonymous.status()).isEqualTo(401);
        assertThat(anonymous.json().get("status").asInt()).isEqualTo(401);

        HttpResult authenticated = get("/api/does-not-exist", session.accessToken());
        assertThat(authenticated.status()).isEqualTo(404);
        assertThat(authenticated.header("Content-Type")).contains("application/json");
        assertThat(authenticated.json().get("status").asInt()).isEqualTo(404);
        assertThat(authenticated.json().get("message").asText()).isEqualTo("Resource not found");

        HttpResult wrongMethod = delete("/api/auth/login", null);
        assertThat(wrongMethod.status()).isEqualTo(405);
        assertThat(wrongMethod.json().get("status").asInt()).isEqualTo(405);
    }
}
