package com.polyglotmesh.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

/**
 * Verifies the production profile keeps the operational surface small and
 * honours HTTPS forwarded by the trusted reverse proxy.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("prod")
class ProductionProfileIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void healthRemainsPublicWhileApiDocsSwaggerAndMetricsAreNotExposed() {
        assertThat(restTemplate.getForEntity("/actuator/health", String.class)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.getForEntity("/actuator/info", String.class)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.getForEntity("/actuator/metrics", String.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(restTemplate.getForEntity("/v3/api-docs", String.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(restTemplate.getForEntity("/swagger-ui.html", String.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void forwardedHttpsFromTheReverseProxyMarksTheSessionCookieSecure() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Forwarded-Proto", "https");
        headers.set("X-Forwarded-For", "203.0.113.10");
        headers.set("X-Forwarded-Host", "polyglotmesh.example");
        Map<String, String> credentials = Map.of(
                "email", "day31-prod-" + UUID.randomUUID() + "@polyglotmesh.test",
                "password", "Correct-Horse-9");

        ResponseEntity<JsonNode> response = restTemplate.postForEntity(
                "/api/auth/register",
                new HttpEntity<>(credentials, headers),
                JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE))
                .isNotNull()
                .contains("polyglotmesh_token=")
                .contains("Secure")
                .contains("HttpOnly")
                .contains("SameSite=Lax");
    }
}
