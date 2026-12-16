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
 * End-to-end checks for real Rust execution through {@code rustc}.
 *
 * <p>The tests are skipped when the backend reports Rust unavailable, so a host
 * without a Rust toolchain never fails the suite. They never simulate a result:
 * the availability endpoint is the gate.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "polyglotmesh.graalvm.setup-timeout=180s",
            "polyglotmesh.execution.rate-limit-enabled=false"
        })
class RustExecutionIntegrationTest extends AuthenticatedApiTestSupport {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void rustExecutesHelloWorldArithmeticFactorialArraysAndLoops() {
        assumeRustIsAvailable();

        JsonNode body = execute("rust", """
                fn factorial(n: u64) -> u64 {
                    let mut result = 1;
                    for value in 2..=n {
                        result *= value;
                    }
                    result
                }

                fn main() {
                    let values = [2, 4, 6, 8];
                    let sum: i32 = values.iter().sum();
                    println!("Hello, Rust!");
                    println!("sum={}", sum);
                    println!("product={}", 7 * 6);
                    println!("factorial={}", factorial(5));
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(body.path("output").asText())
                .isEqualTo("Hello, Rust!\nsum=20\nproduct=42\nfactorial=120\n");
        assertThat(body.path("stderr").asText()).isEmpty();
        assertThat(body.path("error").isNull()).isTrue();
    }

    @Test
    void rustReadsStandardInput() {
        assumeRustIsAvailable();

        JsonNode body = execute("rust", """
                use std::io;

                fn main() {
                    let mut line = String::new();
                    io::stdin().read_line(&mut line).unwrap();
                    let numbers: Vec<i64> = line
                        .split_whitespace()
                        .map(|value| value.parse().unwrap())
                        .collect();
                    println!("{}", numbers[0] + numbers[1]);
                }
                """, "19 23\n");

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("output").asText()).isEqualTo("42\n");
    }

    @Test
    void rustInvalidSyntaxIsACompileError() {
        assumeRustIsAvailable();

        JsonNode body = execute("rust", """
                fn main() {
                    let value = ;
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("status").asText()).isEqualTo("COMPILE_ERROR");
        assertThat(body.path("output").asText()).isEmpty();
        assertThat(body.path("error").asText()).isNotBlank();
        assertThat(body.path("error").asText()).containsIgnoringCase("error");
    }

    @Test
    void rustRuntimeFailureIsSeparateFromACompileError() {
        assumeRustIsAvailable();

        JsonNode body = execute("rust", """
                fn main() {
                    eprintln!("boom");
                    std::process::exit(3);
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("status").asText()).isEqualTo("RUNTIME_ERROR");
        assertThat(body.path("output").asText()).isEmpty();
        assertThat(body.path("stderr").asText()).isEqualTo("boom\n");
        assertThat(body.path("error").asText()).isEqualTo("boom\n");
    }

    @Test
    void unavailableRustReturns501InsteadOfFakeOutput() {
        assumeTrue(!isAvailable("rust"), "Rust is available on this host");

        ResponseEntity<JsonNode> response = post("rust", "fn main() {}", "");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_IMPLEMENTED);
        assertThat(response.getBody().path("status").asInt()).isEqualTo(501);
        assertThat(response.getBody().path("message").asText()).contains("rust");
        assertThat(response.getBody().has("success")).isFalse();
    }

    private void assumeRustIsAvailable() {
        assumeTrue(isAvailable("rust"), "No working Rust toolchain is installed on this host");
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
