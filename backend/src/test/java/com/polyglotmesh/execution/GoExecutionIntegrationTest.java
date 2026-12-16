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
 * End-to-end checks for real Go execution through the {@code go} toolchain.
 *
 * <p>The tests are skipped when the backend reports Go unavailable, so a host
 * without a Go installation never fails the suite. They never simulate a
 * result: the availability endpoint is the gate.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "polyglotmesh.graalvm.setup-timeout=180s",
            "polyglotmesh.execution.rate-limit-enabled=false"
        })
class GoExecutionIntegrationTest extends AuthenticatedApiTestSupport {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void goExecutesHelloWorldArithmeticFactorialArraysAndLoops() {
        assumeGoIsAvailable();

        JsonNode body = execute("go", """
                package main

                import "fmt"

                func factorial(n int) int {
                    result := 1
                    for value := 2; value <= n; value++ {
                        result *= value
                    }
                    return result
                }

                func main() {
                    values := []int{2, 4, 6, 8}
                    sum := 0
                    for _, value := range values {
                        sum += value
                    }
                    fmt.Println("Hello, Go!")
                    fmt.Printf("sum=%d\\n", sum)
                    fmt.Printf("product=%d\\n", 7*6)
                    fmt.Printf("factorial=%d\\n", factorial(5))
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(body.path("output").asText())
                .isEqualTo("Hello, Go!\nsum=20\nproduct=42\nfactorial=120\n");
        assertThat(body.path("stderr").asText()).isEmpty();
        assertThat(body.path("error").isNull()).isTrue();
    }

    @Test
    void goReadsStandardInput() {
        assumeGoIsAvailable();

        JsonNode body = execute("go", """
                package main

                import (
                    "bufio"
                    "fmt"
                    "os"
                    "strconv"
                    "strings"
                )

                func main() {
                    reader := bufio.NewReader(os.Stdin)
                    line, _ := reader.ReadString('\\n')
                    fields := strings.Fields(line)
                    first, _ := strconv.Atoi(fields[0])
                    second, _ := strconv.Atoi(fields[1])
                    fmt.Println(first + second)
                }
                """, "19 23\n");

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("output").asText()).isEqualTo("42\n");
    }

    @Test
    void goInvalidSyntaxIsACompileError() {
        assumeGoIsAvailable();

        JsonNode body = execute("go", """
                package main

                func main() {
                    var value =
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("status").asText()).isEqualTo("COMPILE_ERROR");
        assertThat(body.path("output").asText()).isEmpty();
        assertThat(body.path("error").asText()).isNotBlank();
    }

    @Test
    void goRuntimeFailureIsSeparateFromACompileError() {
        assumeGoIsAvailable();

        JsonNode body = execute("go", """
                package main

                import (
                    "os"
                )

                func main() {
                    os.Stderr.WriteString("boom\\n")
                    os.Exit(3)
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("status").asText()).isEqualTo("RUNTIME_ERROR");
        assertThat(body.path("output").asText()).isEmpty();
        assertThat(body.path("stderr").asText()).isEqualTo("boom\n");
        assertThat(body.path("error").asText()).isEqualTo("boom\n");
    }

    @Test
    void unavailableGoReturns501InsteadOfFakeOutput() {
        assumeTrue(!isAvailable("go"), "Go is available on this host");

        ResponseEntity<JsonNode> response = post("go", "package main\nfunc main() {}", "");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_IMPLEMENTED);
        assertThat(response.getBody().path("status").asInt()).isEqualTo(501);
        assertThat(response.getBody().path("message").asText()).contains("go");
        assertThat(response.getBody().has("success")).isFalse();
    }

    private void assumeGoIsAvailable() {
        assumeTrue(isAvailable("go"), "No working Go toolchain is installed on this host");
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
