package com.polyglotmesh.execution;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.polyglotmesh.support.AuthenticatedApiTestSupport;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Controlled concurrency and admission-control checks against the running
 * application.
 *
 * <p>Two execution slots are configured, so four simultaneous requests must
 * queue rather than fail, and each response must contain only its own program's
 * output. The quota is eight valid requests in a ten-minute window; the test
 * deliberately sends exactly nine and expects the last one to be rejected with
 * {@code 429} and a {@code Retry-After} header. The long window keeps the test
 * deterministic even on a slow host: the whole run finishes well inside it.</p>
 *
 * <p>This is a controlled load, not a stress test: eight short JavaScript
 * programs and one rejected request.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "polyglotmesh.graalvm.setup-timeout=180s",
            "polyglotmesh.execution.rate-limit-enabled=true",
            "polyglotmesh.execution.rate-limit-requests=8",
            "polyglotmesh.execution.rate-limit-window=10m",
            "polyglotmesh.execution.max-concurrent-executions=2",
            "polyglotmesh.execution.acquire-timeout=30s"
        })
class ExecutionAdmissionAndConcurrencyIntegrationTest extends AuthenticatedApiTestSupport {

    private static final int CONCURRENT_REQUESTS = 4;
    private static final int SEQUENTIAL_REQUESTS = 4;

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    @Timeout(240)
    void concurrentExecutionsAreIsolatedAndTheQuotaIsEnforced() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_REQUESTS);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<ResponseEntity<JsonNode>>> futures = new ArrayList<>();
            for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
                String token = "request-" + i;
                futures.add(pool.submit(() -> {
                    start.await();
                    return execute(token);
                }));
            }
            start.countDown();

            Set<String> outputs = new HashSet<>();
            for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
                ResponseEntity<JsonNode> response =
                        futures.get(i).get(180, TimeUnit.SECONDS);

                assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                JsonNode body = response.getBody();
                assertThat(body.path("success").asBoolean()).isTrue();
                assertThat(body.path("status").asText()).isEqualTo("SUCCESS");
                assertThat(body.path("output").asText())
                        .as("output for concurrent request %d", i)
                        .isEqualTo("request-" + i + ":499500\n");
                outputs.add(body.path("output").asText());
            }
            assertThat(outputs).hasSize(CONCURRENT_REQUESTS);
        } finally {
            pool.shutdownNow();
        }

        // Eight requests have now passed the gate; slots must have been released
        // after every one of them.
        for (int i = 0; i < SEQUENTIAL_REQUESTS; i++) {
            String token = "after-" + i;
            ResponseEntity<JsonNode> response = execute(token);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody().path("output").asText())
                    .isEqualTo(token + ":499500\n");
        }

        // The ninth valid request exceeds the configured quota.
        ResponseEntity<JsonNode> rejected = execute("over-quota");

        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(rejected.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("600");

        JsonNode error = rejected.getBody();
        assertThat(error).isNotNull();
        Set<String> fields = new HashSet<>();
        error.fieldNames().forEachRemaining(fields::add);
        assertThat(fields)
                .containsExactlyInAnyOrder("timestamp", "status", "error", "message", "path");
        assertThat(error.path("status").asInt()).isEqualTo(429);
        assertThat(error.path("error").asText()).isEqualTo("Too Many Requests");
        assertThat(error.path("message").asText())
                .contains("Too many execution requests");
        assertThat(error.path("path").asText()).isEqualTo("/api/execute");
        assertThat(Instant.parse(error.path("timestamp").asText())).isNotNull();
        assertThat(error.has("success")).isFalse();
        assertThat(error.has("language")).isFalse();
    }

    private ResponseEntity<JsonNode> execute(String token) {
        String code = "const token = '" + token + "'; "
                + "let sum = 0; "
                + "for (let i = 0; i < 1000; i++) { sum += i; } "
                + "console.log(token + ':' + sum);";

        return restTemplate.postForEntity(
                "/api/execute",
                Map.of("language", "javascript", "code", code, "input", ""),
                JsonNode.class);
    }
}
