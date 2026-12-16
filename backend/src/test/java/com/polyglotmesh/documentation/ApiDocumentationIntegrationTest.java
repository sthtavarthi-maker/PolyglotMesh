package com.polyglotmesh.documentation;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.polyglotmesh.executor.CodeExecutor;
import com.polyglotmesh.support.AuthenticatedApiTestSupport;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Day 20 API contract suite.
 *
 * <p>Verifies that the published OpenAPI document and Swagger UI are reachable,
 * that the document describes the endpoints and DTOs the application actually
 * serves, and that live responses match those documented shapes. Request-level
 * failures must use the uniform {@code ApiError} body; program-level failures
 * must remain HTTP 200 {@code ExecutionResponse} values.</p>
 *
 * <p>The properties match the other integration suites exactly so this class
 * reuses their Spring context instead of paying another GraalVM start. Rate
 * limiting is disabled here because admission control has a dedicated suite
 * that asserts the documented 429 body.</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "polyglotmesh.graalvm.setup-timeout=180s",
            "polyglotmesh.execution.rate-limit-enabled=false"
        })
class ApiDocumentationIntegrationTest extends AuthenticatedApiTestSupport {

    private static final List<String> LANGUAGE_IDS = List.of(
            "java", "python", "javascript", "ruby", "c", "cpp", "rust", "go", "r");

    private static final List<String> EXECUTION_STATUSES = List.of(
            "SUCCESS", "COMPILE_ERROR", "SYNTAX_ERROR", "RUNTIME_ERROR",
            "TIMEOUT", "CANCELLED", "INTERNAL_ERROR");

    private static final List<String> EXECUTION_RESPONSE_FIELDS = List.of(
            "success", "language", "output", "error", "stderr", "status", "executionTimeMs");

    private static final List<String> API_ERROR_FIELDS = List.of(
            "timestamp", "status", "error", "message", "path");

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private List<CodeExecutor> executors;

    // ---------------------------------------------------------------------
    // OpenAPI document
    // ---------------------------------------------------------------------

    @Test
    void openApiDocumentIsAvailableAndCarriesAccurateMetadata() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/v3/api-docs", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType()
                .isCompatibleWith(MediaType.APPLICATION_JSON)).isTrue();

        JsonNode document = response.getBody();
        assertThat(document).isNotNull();
        assertThat(document.path("openapi").asText()).startsWith("3.");
        assertThat(document.path("info").path("title").asText()).isEqualTo("PolyglotMesh API");
        assertThat(document.path("info").path("version").asText()).isEqualTo("0.0.1-SNAPSHOT");
        assertThat(document.path("info").path("description").asText())
                .contains("Java, Python, JavaScript, C, C++, Rust, Go and R")
                .contains("returns 501")
                .contains("HTTP 200")
                .contains("Authentication is required for POST /api/execute");
        assertThat(document.path("components").path("securitySchemes")
                .path("bearerAuth").path("scheme").asText()).isEqualTo("bearer");
    }

    @Test
    void openApiDocumentDescribesOnlyThePublicApiPaths() {
        Set<String> paths = fieldNames(openApiDocument().path("paths"));

        assertThat(paths)
                .containsExactlyInAnyOrder(
                        "/api/execute",
                        "/api/languages",
                        "/api/health",
                        "/api/auth/register",
                        "/api/auth/login",
                        "/api/auth/logout",
                        "/api/auth/me",
                        "/api/programs",
                        "/api/programs/{id}",
                        "/api/programs/{id}/duplicate");
        assertThat(paths).noneMatch(path -> path.startsWith("/actuator"));
    }

    @Test
    void openApiDocumentDescribesProgramManagementEndpoints() {
        JsonNode paths = openApiDocument().path("paths");

        JsonNode programs = paths.path("/api/programs");
        JsonNode create = programs.path("post");
        JsonNode list = programs.path("get");
        assertThat(create.path("security").toString()).contains("bearerAuth");
        assertThat(list.path("security").toString()).contains("bearerAuth");
        assertThat(create.path("responses").has("201")).isTrue();
        assertThat(create.path("responses").has("401")).isTrue();
        assertThat(create.path("responses").path("400").path("content").path("application/json")
                .path("schema").path("$ref").asText()).isEqualTo("#/components/schemas/ApiError");

        JsonNode item = paths.path("/api/programs/{id}");
        assertThat(item.path("get").path("security").toString()).contains("bearerAuth");
        assertThat(item.path("put").path("security").toString()).contains("bearerAuth");
        assertThat(item.path("delete").path("security").toString()).contains("bearerAuth");
        assertThat(item.path("get").path("responses").has("404")).isTrue();
        assertThat(item.path("delete").path("responses").has("204")).isTrue();

        JsonNode duplicate = paths.path("/api/programs/{id}/duplicate").path("post");
        assertThat(duplicate.path("security").toString()).contains("bearerAuth");
        assertThat(duplicate.path("responses").has("201")).isTrue();

        JsonNode schemas = openApiDocument().path("components").path("schemas");
        assertThat(fieldNames(schemas.path("ProgramResponse").path("properties")))
                .containsExactlyInAnyOrder(
                        "id", "title", "description", "sourceCode",
                        "language", "owner", "createdAt", "updatedAt");
        assertThat(fieldNames(schemas.path("ProgramRequest").path("properties")))
                .containsExactlyInAnyOrder(
                        "title", "description", "language", "sourceCode");
    }

    @Test
    void openApiDocumentDescribesTheExecutionEndpointAndStatusCodes() {
        JsonNode operation = openApiDocument()
                .path("paths").path("/api/execute").path("post");

        assertThat(operation.isMissingNode()).isFalse();
        assertThat(operation.path("summary").asText()).isEqualTo("Execute a program");
        assertThat(operation.path("requestBody").path("required").asBoolean()).isTrue();
        assertThat(schemaRef(operation.path("requestBody")))
                .isEqualTo("#/components/schemas/ExecutionRequest");

        assertThat(operation.path("security").toString()).contains("bearerAuth");

        JsonNode responses = operation.path("responses");
        assertThat(fieldNames(responses))
                .containsExactlyInAnyOrder(
                        "200", "400", "401", "405", "413", "415", "429", "500", "501");
        assertThat(schemaRef(responses.path("200")))
                .isEqualTo("#/components/schemas/ExecutionResponse");
        for (String errorCode
                : List.of("400", "401", "405", "413", "415", "429", "500", "501")) {
            assertThat(schemaRef(responses.path(errorCode)))
                    .as("error schema for HTTP %s", errorCode)
                    .isEqualTo("#/components/schemas/ApiError");
        }
        assertThat(responses.path("429").path("headers").has("Retry-After")).isTrue();
        assertThat(responses.path("501").path("description").asText())
                .contains("runtime");
    }

    @Test
    void openApiDocumentDescribesRequestAndResponseSchemas() {
        JsonNode schemas = openApiDocument().path("components").path("schemas");

        assertThat(fieldNames(schemas)).contains(
                "ExecutionRequest", "ExecutionResponse", "ApiError",
                "LanguageStatus", "LanguagesResponse", "HealthResponse");

        JsonNode request = schemas.path("ExecutionRequest");
        assertThat(fieldNames(request.path("properties")))
                .containsExactlyInAnyOrder("language", "code", "input");
        assertThat(requiredFields(request)).containsExactlyInAnyOrder("code", "language");
        assertThat(enumValues(request.path("properties").path("language")))
                .containsExactlyElementsOf(LANGUAGE_IDS);
        assertThat(request.path("properties").path("language").path("maxLength").asInt())
                .isEqualTo(32);
        assertThat(request.path("properties").path("code").path("maxLength").asInt())
                .isEqualTo(100_000);
        assertThat(request.path("properties").path("input").path("maxLength").asInt())
                .isEqualTo(10_000);

        JsonNode execution = schemas.path("ExecutionResponse");
        assertThat(fieldNames(execution.path("properties")))
                .containsExactlyInAnyOrderElementsOf(EXECUTION_RESPONSE_FIELDS);
        assertThat(requiredFields(execution))
                .containsExactlyInAnyOrderElementsOf(EXECUTION_RESPONSE_FIELDS);
        assertThat(enumValues(execution.path("properties").path("status")))
                .containsExactlyElementsOf(EXECUTION_STATUSES);
        assertThat(textValues(execution.path("properties").path("error").path("type")))
                .containsExactlyInAnyOrder("string", "null");

        JsonNode error = schemas.path("ApiError");
        assertThat(fieldNames(error.path("properties")))
                .containsExactlyInAnyOrderElementsOf(API_ERROR_FIELDS);
        assertThat(requiredFields(error))
                .containsExactlyInAnyOrderElementsOf(API_ERROR_FIELDS);
        assertThat(error.path("properties").path("timestamp").path("format").asText())
                .isEqualTo("date-time");

        JsonNode language = schemas.path("LanguageStatus");
        assertThat(fieldNames(language.path("properties")))
                .containsExactlyInAnyOrder("id", "displayName", "available");
        assertThat(requiredFields(language))
                .containsExactlyInAnyOrder("id", "displayName", "available");

        JsonNode languages = schemas.path("LanguagesResponse");
        assertThat(fieldNames(languages.path("properties"))).containsExactly("languages");
        assertThat(requiredFields(languages)).containsExactly("languages");
        assertThat(languages.path("properties").path("languages").path("items").path("$ref").asText())
                .isEqualTo("#/components/schemas/LanguageStatus");

        JsonNode health = schemas.path("HealthResponse");
        assertThat(fieldNames(health.path("properties")))
                .containsExactlyInAnyOrder("status", "application");
        assertThat(requiredFields(health))
                .containsExactlyInAnyOrder("status", "application");
    }

    @Test
    void openApiDocumentDescribesTheLanguageAndHealthEndpoints() {
        JsonNode paths = openApiDocument().path("paths");

        JsonNode languages = paths.path("/api/languages").path("get");
        assertThat(languages.isMissingNode()).isFalse();
        assertThat(schemaRef(languages.path("responses").path("200")))
                .isEqualTo("#/components/schemas/LanguagesResponse");
        assertThat(languages.has("requestBody")).isFalse();

        JsonNode health = paths.path("/api/health").path("get");
        assertThat(health.isMissingNode()).isFalse();
        assertThat(schemaRef(health.path("responses").path("200")))
                .isEqualTo("#/components/schemas/HealthResponse");
        assertThat(health.has("requestBody")).isFalse();
    }

    @Test
    void swaggerUiIsServed() {
        ResponseEntity<String> index =
                restTemplate.getForEntity("/swagger-ui/index.html", String.class);

        assertThat(index.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(index.getBody()).contains("Swagger UI");

        // TestRestTemplate follows the redirect from the configured shortcut.
        ResponseEntity<String> shortcut =
                restTemplate.getForEntity("/swagger-ui.html", String.class);

        assertThat(shortcut.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(shortcut.getBody()).contains("Swagger UI");
    }

    // ---------------------------------------------------------------------
    // Live execution contract
    // ---------------------------------------------------------------------

    @Test
    void executionSuccessMatchesTheDocumentedShapeAndReadsStandardInput() {
        ResponseEntity<JsonNode> response = restTemplate.postForEntity(
                "/api/execute",
                Map.of(
                        "language", "javascript",
                        "code", "const name = readLine(); console.log('Hello ' + name);",
                        "input", "PolyglotMesh\n"),
                JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(fieldNames(body))
                .containsExactlyInAnyOrderElementsOf(EXECUTION_RESPONSE_FIELDS);

        assertThat(body.path("success").asBoolean()).isTrue();
        assertThat(body.path("language").asText()).isEqualTo("javascript");
        assertThat(body.path("output").asText()).isEqualTo("Hello PolyglotMesh\n");
        assertThat(body.has("error")).isTrue();
        assertThat(body.path("error").isNull()).isTrue();
        assertThat(body.path("stderr").asText()).isEmpty();
        assertThat(body.path("status").asText()).isEqualTo("SUCCESS");
        assertThat(body.path("executionTimeMs").asLong()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void missingCodeReturnsTheDocumented400ErrorShape() {
        ResponseEntity<JsonNode> response = restTemplate.postForEntity(
                "/api/execute", Map.of("language", "javascript"), JsonNode.class);

        assertApiError(response, HttpStatus.BAD_REQUEST, "code must not be blank");
    }

    @Test
    void unknownLanguageReturnsTheDocumented400ErrorShape() {
        ResponseEntity<JsonNode> response = post(
                Map.of("language", "cobol", "code", "DISPLAY 'HI'", "input", ""));

        assertApiError(response, HttpStatus.BAD_REQUEST, "Unknown language 'cobol'");
    }

    @Test
    void unavailableLanguageReturnsTheDocumented501ErrorShape() {
        ResponseEntity<JsonNode> response = post(
                Map.of("language", "ruby", "code", "puts 'hello'", "input", ""));

        assertApiError(response, HttpStatus.NOT_IMPLEMENTED,
                "No execution engine is available for 'ruby'");
    }

    @Test
    void unsupportedMethodReturnsTheDocumented405ErrorShape() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/api/execute", JsonNode.class);

        assertApiError(response, HttpStatus.METHOD_NOT_ALLOWED,
                "HTTP method not supported for this endpoint.");
    }

    @Test
    void unsupportedMediaTypeReturnsTheDocumented415ErrorShape() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);
        ResponseEntity<JsonNode> response = restTemplate.postForEntity(
                "/api/execute",
                new HttpEntity<>("console.log('hi');", headers),
                JsonNode.class);

        assertApiError(response, HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "Unsupported content type. Use application/json.");
    }

    // ---------------------------------------------------------------------
    // Language and health contract
    // ---------------------------------------------------------------------

    @Test
    void languageListingMatchesTheDocumentedShapeAndAvailability() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/api/languages", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(fieldNames(body)).containsExactly("languages");

        JsonNode languages = body.path("languages");
        assertThat(languages.isArray()).isTrue();
        assertThat(languages.size()).isEqualTo(LANGUAGE_IDS.size());

        List<String> ids = new ArrayList<>();
        Map<String, Boolean> availability = new LinkedHashMap<>();
        for (JsonNode language : languages) {
            assertThat(fieldNames(language))
                    .containsExactlyInAnyOrder("id", "displayName", "available");
            assertThat(language.path("displayName").asText()).isNotBlank();

            String id = language.path("id").asText();
            ids.add(id);
            availability.put(id, language.path("available").asBoolean());
        }

        assertThat(ids).containsExactlyElementsOf(LANGUAGE_IDS);

        // Availability is a live capability check, so native languages must
        // follow the registered executors rather than a hard-coded list.
        // Languages without an adapter stay false.
        Map<String, Boolean> expected = new LinkedHashMap<>();
        LANGUAGE_IDS.forEach(id -> expected.put(id, false));
        executors.forEach(executor ->
                expected.put(executor.language().id(), executor.isAvailable()));

        assertThat(availability)
                .containsAllEntriesOf(expected)
                .containsEntry("java", true)
                .containsEntry("python", true)
                .containsEntry("javascript", true)
                .containsEntry("ruby", false);
    }

    @Test
    void healthMatchesTheDocumentedShape() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/api/health", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(fieldNames(body)).containsExactlyInAnyOrder("status", "application");
        assertThat(body.path("status").asText()).isEqualTo("UP");
        assertThat(body.path("application").asText()).isEqualTo("PolyglotMesh");
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private JsonNode openApiDocument() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/v3/api-docs", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private ResponseEntity<JsonNode> post(Map<String, String> body) {
        return restTemplate.postForEntity("/api/execute", body, JsonNode.class);
    }

    private void assertApiError(
            ResponseEntity<JsonNode> response, HttpStatus expectedStatus, String messageFragment) {
        assertThat(response.getStatusCode()).isEqualTo(expectedStatus);

        JsonNode body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(fieldNames(body)).containsExactlyInAnyOrderElementsOf(API_ERROR_FIELDS);
        assertThat(body.path("status").asInt()).isEqualTo(expectedStatus.value());
        assertThat(body.path("error").asText()).isEqualTo(expectedStatus.getReasonPhrase());
        assertThat(body.path("message").asText()).contains(messageFragment);
        assertThat(body.path("path").asText()).isEqualTo("/api/execute");
        assertThat(Instant.parse(body.path("timestamp").asText())).isNotNull();

        // Program-level fields must never appear on a request-level error.
        assertThat(body.has("success")).isFalse();
        assertThat(body.has("language")).isFalse();
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static List<String> requiredFields(JsonNode schema) {
        List<String> names = new ArrayList<>();
        schema.path("required").forEach(node -> names.add(node.asText()));
        return names;
    }

    private static List<String> enumValues(JsonNode schema) {
        List<String> values = new ArrayList<>();
        schema.path("enum").forEach(node -> values.add(node.asText()));
        return values;
    }

    private static List<String> textValues(JsonNode node) {
        List<String> values = new ArrayList<>();
        if (node.isArray()) {
            node.forEach(element -> values.add(element.asText()));
        } else if (!node.isMissingNode()) {
            values.add(node.asText());
        }
        return values;
    }

    private static String schemaRef(JsonNode parent) {
        return parent.path("content").path("application/json")
                .path("schema").path("$ref").asText();
    }
}
