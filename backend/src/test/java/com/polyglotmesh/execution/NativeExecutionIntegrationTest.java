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
 * End-to-end checks for real C and C++ execution.
 *
 * <p>The tests are skipped when the backend reports the language as
 * unavailable. That is deliberate: a host without a working native compiler
 * must not make the suite fail, but it must also never be reported as
 * executable. The tests therefore ask {@code GET /api/languages} first.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "polyglotmesh.graalvm.setup-timeout=180s",
            "polyglotmesh.execution.rate-limit-enabled=false"
        })
class NativeExecutionIntegrationTest extends AuthenticatedApiTestSupport {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void cExecutesHelloWorldArithmeticFactorialArraysAndLoops() {
        assumeCIsAvailable();

        JsonNode body = execute("c", """
                #include <stdio.h>

                long factorial(int n) {
                    long result = 1;
                    for (int i = 2; i <= n; i++) {
                        result *= i;
                    }
                    return result;
                }

                int main(void) {
                    int values[] = {2, 4, 6, 8};
                    int sum = 0;
                    for (int i = 0; i < 4; i++) {
                        sum += values[i];
                    }
                    printf("Hello, C!\\n");
                    printf("sum=%d\\n", sum);
                    printf("product=%d\\n", 7 * 6);
                    printf("factorial=%ld\\n", factorial(5));
                    return 0;
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(body.path("output").asText())
                .isEqualTo("Hello, C!\nsum=20\nproduct=42\nfactorial=120\n");
        assertThat(body.path("stderr").asText()).isEmpty();
        assertThat(body.path("error").isNull()).isTrue();
    }

    @Test
    void cReadsStandardInput() {
        assumeCIsAvailable();

        JsonNode body = execute("c", """
                #include <stdio.h>

                int main(void) {
                    int first;
                    int second;
                    if (scanf("%d %d", &first, &second) != 2) {
                        return 1;
                    }
                    printf("%d\\n", first + second);
                    return 0;
                }
                """, "19 23\n");

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("output").asText()).isEqualTo("42\n");
    }

    @Test
    void cInvalidSyntaxIsACompileError() {
        assumeCIsAvailable();

        JsonNode body = execute("c", """
                int main(void) {
                    int value = ;
                    return value;
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("status").asText()).isEqualTo("COMPILE_ERROR");
        assertThat(body.path("output").asText()).isEmpty();
        assertThat(body.path("error").asText()).isNotBlank();
        assertThat(body.path("error").asText()).containsIgnoringCase("error");
    }

    @Test
    void cRuntimeFailureIsSeparateFromACompileError() {
        assumeCIsAvailable();

        JsonNode body = execute("c", """
                #include <stdio.h>

                int main(void) {
                    fprintf(stderr, "boom\\n");
                    return 3;
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("status").asText()).isEqualTo("RUNTIME_ERROR");
        assertThat(body.path("output").asText()).isEmpty();
        assertThat(body.path("stderr").asText()).isEqualTo("boom\n");
        assertThat(body.path("error").asText()).isEqualTo("boom\n");
    }

    @Test
    void cppExecutesHelloWorldArithmeticFactorialArraysAndLoops() {
        assumeCppIsAvailable();

        JsonNode body = execute("cpp", """
                #include <iostream>
                #include <vector>

                long factorial(int n) {
                    long result = 1;
                    for (int i = 2; i <= n; ++i) {
                        result *= i;
                    }
                    return result;
                }

                int main() {
                    std::vector<int> values{2, 4, 6, 8};
                    int sum = 0;
                    for (int value : values) {
                        sum += value;
                    }
                    std::cout << "Hello, C++!" << std::endl;
                    std::cout << "sum=" << sum << std::endl;
                    std::cout << "product=" << 7 * 6 << std::endl;
                    std::cout << "factorial=" << factorial(5) << std::endl;
                    return 0;
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(body.path("output").asText())
                .isEqualTo("Hello, C++!\nsum=20\nproduct=42\nfactorial=120\n");
        assertThat(body.path("stderr").asText()).isEmpty();
        assertThat(body.path("error").isNull()).isTrue();
    }

    @Test
    void cppReadsStandardInput() {
        assumeCppIsAvailable();

        JsonNode body = execute("cpp", """
                #include <iostream>

                int main() {
                    int first;
                    int second;
                    if (!(std::cin >> first >> second)) {
                        return 1;
                    }
                    std::cout << (first + second) << std::endl;
                    return 0;
                }
                """, "19 23\n");

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("output").asText()).isEqualTo("42\n");
    }

    @Test
    void cppInvalidSyntaxIsACompileError() {
        assumeCppIsAvailable();

        JsonNode body = execute("cpp", """
                int main() {
                    int value = ;
                    return value;
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("status").asText()).isEqualTo("COMPILE_ERROR");
        assertThat(body.path("output").asText()).isEmpty();
        assertThat(body.path("error").asText()).isNotBlank();
        assertThat(body.path("error").asText()).containsIgnoringCase("error");
    }

    @Test
    void cppRuntimeFailureIsSeparateFromACompileError() {
        assumeCppIsAvailable();

        JsonNode body = execute("cpp", """
                #include <iostream>

                int main() {
                    std::cerr << "boom" << std::endl;
                    return 4;
                }
                """, "");

        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("status").asText()).isEqualTo("RUNTIME_ERROR");
        assertThat(body.path("output").asText()).isEmpty();
        assertThat(body.path("stderr").asText()).isEqualTo("boom\n");
        assertThat(body.path("error").asText()).isEqualTo("boom\n");
    }

    private void assumeCIsAvailable() {
        assumeTrue(isAvailable("c"), "No working C compiler is installed on this host");
    }

    private void assumeCppIsAvailable() {
        assumeTrue(isAvailable("cpp"), "No working C++ compiler is installed on this host");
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
        ResponseEntity<JsonNode> response = restTemplate.postForEntity(
                "/api/execute",
                Map.of("language", language, "code", code, "input", input),
                JsonNode.class);

        assertThat(response.getStatusCode())
                .as("HTTP status for %s", language)
                .isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }
}
