package com.polyglotmesh.execution;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.polyglotmesh.support.AuthenticatedApiTestSupport;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Contract between language discovery and execution.
 *
 * <p>{@code GET /api/languages} is the only source of truth the frontend uses to
 * enable Run. This suite checks the matching backend behaviour for every
 * registered language: a language reported as unavailable must answer {@code 501}
 * with the uniform {@code ApiError} body, and a language reported as available
 * must produce a normal execution response (HTTP 200 with a {@code status})
 * instead of a 501.</p>
 *
 * <p>The test is deliberately host-independent. It does not hard-code which
 * native toolchains are installed; it reads the live availability map and checks
 * that execution agrees with it. On this development machine Ruby, Rust, Go and R
 * are reported unavailable, while Java, Python, JavaScript, C and C++ execute.
 * The trivial {@code x} program is enough to distinguish availability from
 * execution: a real engine classifies it as a compile/runtime error, while a
 * missing engine is rejected before any code runs.</p>
 *
 * <p>The setup budget is raised because the first GraalPy context on a loaded
 * test JVM can exceed the 60 s production default. Rate limiting is disabled so
 * the nine sequential requests are not throttled.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "polyglotmesh.graalvm.setup-timeout=180s",
            "polyglotmesh.execution.rate-limit-enabled=false"
        })
class LanguageAvailabilityContractIntegrationTest extends AuthenticatedApiTestSupport {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void executionAgreesWithTheAdvertisedAvailabilityOfEveryLanguage() {
        Map<String, Boolean> availability = languageAvailability();
        assertThat(availability).isNotEmpty();

        for (Map.Entry<String, Boolean> entry : availability.entrySet()) {
            String language = entry.getKey();
            boolean available = entry.getValue();

            ResponseEntity<JsonNode> response = post(language);
            assertThat(response.getBody()).as("response body for %s", language).isNotNull();

            if (available) {
                assertThat(response.getStatusCode())
                        .as("%s is advertised as available", language)
                        .isEqualTo(HttpStatus.OK);
                assertThat(response.getStatusCode())
                        .as("%s must not answer 501", language)
                        .isNotEqualTo(HttpStatus.NOT_IMPLEMENTED);
                assertThat(response.getBody().path("success").isBoolean())
                        .as("%s returns an execution result", language)
                        .isTrue();
                assertThat(response.getBody().path("status").isTextual())
                        .as("%s returns an execution status", language)
                        .isTrue();
                assertThat(response.getBody().path("status").asText())
                        .as("%s status", language)
                        .isNotBlank();
                assertThat(response.getBody().has("output")).isTrue();
                assertThat(response.getBody().has("stderr")).isTrue();
            } else {
                assertThat(response.getStatusCode())
                        .as("%s is advertised as unavailable", language)
                        .isEqualTo(HttpStatus.NOT_IMPLEMENTED);
                assertThat(response.getBody().path("status").asInt())
                        .as("error body status for %s", language)
                        .isEqualTo(501);
                assertThat(response.getBody().path("message").asText())
                        .as("error message for %s", language)
                        .contains(language);
                assertThat(response.getBody().has("success"))
                        .as("%s must not pretend to have executed", language)
                        .isFalse();
                assertThat(response.getBody().has("output")).isFalse();
            }
        }
    }

    @Test
    void everyRegisteredLanguageHasOneAvailabilityEntry() {
        Map<String, Boolean> availability = languageAvailability();

        assertThat(availability.keySet()).containsExactlyInAnyOrder(
                "java", "python", "javascript", "ruby", "c", "cpp", "rust", "go", "r");
        assertThat(availability.values()).doesNotContainNull();
    }

    private Map<String, Boolean> languageAvailability() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/api/languages", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();

        Map<String, Boolean> availability = new LinkedHashMap<>();
        for (JsonNode language : response.getBody().path("languages")) {
            availability.put(
                    language.path("id").asText(), language.path("available").asBoolean());
        }
        return availability;
    }

    private ResponseEntity<JsonNode> post(String language) {
        return restTemplate.postForEntity(
                "/api/execute",
                Map.of("language", language, "code", "x", "input", ""),
                JsonNode.class);
    }
}
