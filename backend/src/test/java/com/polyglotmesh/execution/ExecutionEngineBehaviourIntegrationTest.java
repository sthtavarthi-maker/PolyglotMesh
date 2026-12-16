package com.polyglotmesh.execution;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.polyglotmesh.support.AuthenticatedApiTestSupport;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * End-to-end reliability checks for the executable languages.
 *
 * <p>These complement the per-adapter integration tests by exercising ordinary
 * language constructs (variables, arithmetic, conditionals, loops, functions),
 * empty and multi-value standard input, the complete set of known-but-not-yet
 * executable languages, and isolation between successive requests through the
 * public API.</p>
 *
 * <p>The setup budget is raised for the same reason as the diagnostics suite:
 * the first GraalPy context on a loaded test JVM can exceed the 60 s production
 * default. Rate limiting is disabled so a test that issues several requests in a
 * row is not throttled; admission control has its own dedicated suite.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "polyglotmesh.graalvm.setup-timeout=180s",
            "polyglotmesh.execution.rate-limit-enabled=false"
        })
class ExecutionEngineBehaviourIntegrationTest extends AuthenticatedApiTestSupport {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void executesJavaScriptLanguageConstructs() {
        assertSuccess("javascript", """
                const a = 7;
                const b = 5;
                let total = 0;
                for (let i = 0; i < 4; i++) {
                  total += i;
                }
                function classify(n) {
                  return n % 2 === 0 ? 'even' : 'odd';
                }
                if (a > b) {
                  console.log('sum=' + (a + b));
                }
                console.log('loop=' + total);
                console.log('classify=' + classify(a));
                """, "", "sum=12\nloop=6\nclassify=odd\n");
    }

    @Test
    void executesPythonLanguageConstructs() {
        assertSuccess("python", """
                a = 7
                b = 5
                total = 0
                for i in range(4):
                    total += i

                def classify(n):
                    return 'even' if n % 2 == 0 else 'odd'

                if a > b:
                    print('sum=' + str(a + b))
                print('loop=' + str(total))
                print('classify=' + classify(a))
                """, "", "sum=12\nloop=6\nclassify=odd\n");
    }

    @Test
    void executesJavaLanguageConstructs() {
        assertSuccess("java", """
                public class Main {
                    static String classify(int n) {
                        return n % 2 == 0 ? "even" : "odd";
                    }

                    public static void main(String[] args) {
                        int a = 7;
                        int b = 5;
                        int total = 0;
                        for (int i = 0; i < 4; i++) {
                            total += i;
                        }
                        if (a > b) {
                            System.out.println("sum=" + (a + b));
                        }
                        System.out.println("loop=" + total);
                        System.out.println("classify=" + classify(a));
                    }
                }
                """, "", "sum=12\nloop=6\nclassify=odd\n");
    }

    @Test
    void javascriptHandlesEmptyStandardInput() {
        assertSuccess("javascript", """
                const line = readLine();
                console.log(line === null ? 'no input' : line);
                """, "", "no input\n");
    }

    @Test
    void pythonHandlesEmptyStandardInput() {
        assertSuccess("python", """
                import sys
                data = sys.stdin.read()
                print('empty=' + str(len(data) == 0))
                """, "", "empty=True\n");
    }

    @Test
    void javaHandlesEmptyStandardInput() {
        assertSuccess("java", """
                public class Main {
                    public static void main(String[] args) throws Exception {
                        int first = System.in.read();
                        System.out.println(first == -1 ? "empty" : "value");
                    }
                }
                """, "", "empty\n");
    }

    @Test
    void javascriptReadsMultipleInputLines() {
        assertSuccess("javascript", """
                const first = Number(readLine());
                const second = Number(readLine());
                console.log(first + second);
                """, "19\n23\n", "42\n");
    }

    @Test
    void javaReadsMultipleInputLines() {
        assertSuccess("java", """
                import java.util.Scanner;

                public class Main {
                    public static void main(String[] args) {
                        Scanner scanner = new Scanner(System.in);
                        int first = scanner.nextInt();
                        int second = scanner.nextInt();
                        System.out.println(first + second);
                    }
                }
                """, "19\n23\n", "42\n");
    }

    @Test
    void preservesMultiLineOutputFormatting() {
        assertSuccess("javascript", """
                console.log('line one');
                console.log('line two');
                console.log('line three');
                """, "", "line one\nline two\nline three\n");
    }

    @Test
    void languageIdentifiersAreCaseInsensitiveAndTrimmed() {
        assertSuccess("JavaScript", "console.log('ok');", "", "ok\n");
        assertSuccess(" PYTHON ", "print('ok')", "", "ok\n");
    }

    @Test
    void knownLanguagesWithoutAnAdapterAnswer501() {
        for (String language : List.of("ruby")) {
            ResponseEntity<JsonNode> response =
                    post(Map.of("language", language, "code", "x", "input", ""));

            assertThat(response.getStatusCode())
                    .as("HTTP status for %s", language)
                    .isEqualTo(HttpStatus.NOT_IMPLEMENTED);
            assertThat(response.getBody().path("status").asInt())
                    .as("error body status for %s", language)
                    .isEqualTo(501);
            assertThat(response.getBody().path("message").asText())
                    .as("error message for %s", language)
                    .contains(language);
            assertThat(response.getBody().has("success")).isFalse();
        }
    }

    @Test
    void rejectsMalformedLanguageIdentifiers() {
        ResponseEntity<JsonNode> notAnId =
                post(Map.of("language", "c++", "code", "int main() {}", "input", ""));
        assertThat(notAnId.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(notAnId.getBody().path("status").asInt()).isEqualTo(400);
        assertThat(notAnId.getBody().path("message").asText())
                .contains("Unknown language 'c++'");

        ResponseEntity<JsonNode> tooLong =
                post(Map.of("language", "x".repeat(33), "code", "x", "input", ""));
        assertThat(tooLong.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(tooLong.getBody().path("message").asText())
                .contains("language must be at most 32 characters");

        ResponseEntity<JsonNode> blank =
                post(Map.of("language", "  ", "code", "x", "input", ""));
        assertThat(blank.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(blank.getBody().path("message").asText())
                .contains("language must not be blank");
    }

    @Test
    void javascriptGlobalsDoNotLeakBetweenExecutions() {
        assertSuccess("javascript", "globalThis.leaked = 'yes';", "", "");

        assertSuccess("javascript",
                "console.log(typeof globalThis.leaked);", "", "undefined\n");
    }

    @Test
    void pythonGlobalsDoNotLeakBetweenExecutions() {
        assertSuccess("python", "leaked = 'yes'", "", "");

        assertSuccess("python", "print('leaked' in globals())", "", "False\n");
    }

    @Test
    void javaStaticStateDoesNotLeakBetweenExecutions() {
        assertSuccess("java", """
                public class Main {
                    static int counter = 41;

                    public static void main(String[] args) {
                        counter++;
                    }
                }
                """, "", "");

        assertSuccess("java", """
                public class Main {
                    static int counter;

                    public static void main(String[] args) {
                        System.out.println(counter);
                    }
                }
                """, "", "0\n");
    }

    @Test
    void runtimeFailureDoesNotAffectTheNextExecution() {
        JsonNode failed = execute("javascript", "throw new Error('boom');", "");
        assertThat(failed.path("success").asBoolean()).isFalse();
        assertThat(failed.path("status").asText()).isEqualTo("RUNTIME_ERROR");

        assertSuccess("javascript", "console.log('recovered');", "", "recovered\n");
    }

    /**
     * Executes code and asserts the success contract. The expected language id is
     * derived from the request, because the API normalises case and whitespace.
     */
    private JsonNode assertSuccess(
            String language, String code, String input, String expectedOutput) {
        JsonNode body = execute(language, code, input);
        String expectedId = language.trim().toLowerCase(Locale.ROOT);

        assertThat(body.path("success").asBoolean())
                .as("success for %s", language)
                .isTrue();
        assertThat(body.path("language").asText()).isEqualTo(expectedId);
        assertThat(body.path("output").asText()).isEqualTo(expectedOutput);
        assertThat(body.path("stderr").asText()).isEmpty();
        assertThat(body.path("error").isNull()).isTrue();
        assertThat(body.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(body.path("executionTimeMs").asLong()).isGreaterThanOrEqualTo(0);
        return body;
    }

    private JsonNode execute(String language, String code, String input) {
        ResponseEntity<JsonNode> response =
                post(Map.of("language", language, "code", code, "input", input));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = response.getBody();
        assertThat(body).isNotNull();
        return body;
    }

    private ResponseEntity<JsonNode> post(Map<String, String> body) {
        return restTemplate.postForEntity("/api/execute", body, JsonNode.class);
    }
}
