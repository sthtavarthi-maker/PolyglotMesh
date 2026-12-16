package com.polyglotmesh.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.polyglotmesh.support.AuthenticatedApiTestSupport;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * End-to-end checks for real R execution through {@code Rscript}.
 *
 * <p>R is interpreted, so there is no separate compile step: syntax and runtime
 * problems both surface as {@code RUNTIME_ERROR} with the interpreter's
 * diagnostics. The tests are skipped when the backend reports R unavailable, so
 * a host without R never fails the suite.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "polyglotmesh.graalvm.setup-timeout=180s",
            "polyglotmesh.execution.rate-limit-enabled=false"
        })
class RExecutionIntegrationTest extends AuthenticatedApiTestSupport {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void rExecutesHelloWorldArithmeticFactorialArraysAndLoops() {
        assumeRIsAvailable();

        JsonNode body = execute("r", """
                factorial_value <- function(n) {
                    result <- 1
                    for (value in 2:n) {
                        result <- result * value
                    }
                    result
                }

                values <- c(2, 4, 6, 8)
                cat("Hello, R!\\n")
                cat("sum=", sum(values), "\\n", sep = "")
                cat("product=", 7 * 6, "\\n", sep = "")
                cat("factorial=", factorial_value(5), "\\n", sep = "")
                """, "");

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(body.path("output").asText())
                .isEqualTo("Hello, R!\nsum=20\nproduct=42\nfactorial=120\n");
        assertThat(body.path("stderr").asText()).isEmpty();
        assertThat(body.path("error").isNull()).isTrue();
    }

    @Test
    void rReadsStandardInput() {
        assumeRIsAvailable();

        JsonNode body = execute("r", """
                line <- readLines("stdin", n = 1, warn = FALSE)
                values <- as.integer(strsplit(trimws(line), "\\\\s+")[[1]])
                cat(values[1] + values[2], "\\n", sep = "")
                """, "19 23\n");

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("output").asText()).isEqualTo("42\n");
    }

    @Test
    void rInvalidSyntaxIsARuntimeErrorBecauseThereIsNoCompileStep() {
        assumeRIsAvailable();

        JsonNode body = execute("r", """
                value <- (
                """, "");

        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("status").asText()).isEqualTo("RUNTIME_ERROR");
        assertThat(body.path("output").asText()).isEmpty();
        assertThat(body.path("error").asText()).isNotBlank();
        assertThat(body.path("stderr").asText()).isNotBlank();
    }

    @Test
    void rRuntimeFailureCarriesTheInterpreterDiagnostic() {
        assumeRIsAvailable();

        JsonNode body = execute("r", """
                cat("before\\n")
                stop("boom")
                """, "");

        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("status").asText()).isEqualTo("RUNTIME_ERROR");
        assertThat(body.path("output").asText()).isEqualTo("before\n");
        assertThat(body.path("stderr").asText()).contains("boom");
        assertThat(body.path("error").asText()).contains("boom");
    }

    @Test
    void unavailableRReturns501InsteadOfFakeOutput() {
        assumeTrue(!isAvailable("r"), "R is available on this host");

        ResponseEntity<JsonNode> response = post("r", "cat(\"hello\\n\")", "");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_IMPLEMENTED);
        assertThat(response.getBody().path("status").asInt()).isEqualTo(501);
        assertThat(response.getBody().path("message").asText()).contains("r");
        assertThat(response.getBody().has("success")).isFalse();
    }

    private void assumeRIsAvailable() {
        assumeTrue(isAvailable("r"), "No working Rscript is installed on this host");
    }

    private boolean isAvailable(String language) {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/api/languages", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        for (JsonNode node : response.getBody().path("languages")) {
            if (language.equals(node.path("id").asText())) {
                return node.path("available").asBoolean();
            }
        }
        return false;
    }

    private JsonNode execute(String language, String code, String input) {
        ResponseEntity<JsonNode> response = post(language, code, input);
        assertThat(response.getStatusCode())
                .as("HTTP status for %s", language)
                .isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private ResponseEntity<JsonNode> post(String language, String code, String input) {
        return restTemplate.postForEntity(
                "/api/execute",
                Map.of("language", language, "code", code, "input", input),
                JsonNode.class);
    }
}
