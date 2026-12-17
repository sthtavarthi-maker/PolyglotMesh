package com.polyglotmesh;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Day 31 final integration journey through the real HTTP API.
 *
 * <p>Uses the browser-style HttpOnly session cookie, an allowed CORS origin and
 * the public endpoints in the order a signed-in user exercises them: register,
 * restore session, save, list, update, execute, duplicate, delete and sign out.
 * This complements the focused authentication, program and CORS suites by
 * tying the completed features together in one flow.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FinalIntegrationJourneyTest {

    private static final String ALLOWED_ORIGIN = "http://localhost:5173";
    private static final String PASSWORD = "Correct-Horse-9";

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void signedInUserCanManageAndRunProgramsUsingTheBrowserSessionCookie() {
        String email = "day31-journey-" + UUID.randomUUID() + "@polyglotmesh.test";

        ResponseEntity<JsonNode> registration = exchange(
                HttpMethod.POST,
                "/api/auth/register",
                Map.of("email", email, "password", PASSWORD),
                null);
        assertThat(registration.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(registration.getHeaders().getAccessControlAllowOrigin())
                .isEqualTo(ALLOWED_ORIGIN);
        assertThat(registration.getHeaders().getAccessControlAllowCredentials()).isTrue();
        String setCookie = registration.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
                .isNotNull()
                .contains("polyglotmesh_token=")
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .contains("Path=/");
        String cookie = setCookie.split(";", 2)[0];
        JsonNode account = registration.getBody().path("user");
        String accountId = account.path("id").asText();

        ResponseEntity<JsonNode> me = exchangeWithoutBody(
                HttpMethod.GET, "/api/auth/me", cookie);
        assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(me.getBody().path("id").asText()).isEqualTo(accountId);
        assertThat(me.getBody().path("email").asText()).isEqualTo(email);

        Map<String, Object> createBody = programBody(
                "Day 31 journey",
                "saved by the final integration test",
                "javascript",
                "console.log('draft 42');");
        ResponseEntity<JsonNode> created = exchange(
                HttpMethod.POST, "/api/programs", createBody, cookie);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getHeaders().getAccessControlAllowOrigin())
                .isEqualTo(ALLOWED_ORIGIN);
        JsonNode saved = created.getBody();
        String id = saved.path("id").asText();
        String createdAt = saved.path("createdAt").asText();
        Instant firstUpdatedAt = Instant.parse(saved.path("updatedAt").asText());
        assertThat(id).isNotBlank();
        assertThat(saved.path("owner").asText()).isEqualTo(accountId);
        assertThat(saved.path("title").asText()).isEqualTo("Day 31 journey");

        ResponseEntity<JsonNode> listed = exchangeWithoutBody(
                HttpMethod.GET, "/api/programs", cookie);
        assertThat(listed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listed.getBody().size()).isEqualTo(1);
        assertThat(listed.getBody().get(0).path("id").asText()).isEqualTo(id);

        ResponseEntity<JsonNode> updated = exchange(
                HttpMethod.PUT,
                "/api/programs/" + id,
                programBody(
                        "Day 31 journey updated",
                        "edited before running",
                        "javascript",
                        "console.log('day31 update');"),
                cookie);
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updated.getHeaders().getAccessControlAllowOrigin())
                .isEqualTo(ALLOWED_ORIGIN);
        JsonNode updatedProgram = updated.getBody();
        assertThat(updatedProgram.path("id").asText()).isEqualTo(id);
        assertThat(updatedProgram.path("createdAt").asText()).isEqualTo(createdAt);
        assertThat(Instant.parse(updatedProgram.path("updatedAt").asText()))
                .isAfter(firstUpdatedAt);
        assertThat(updatedProgram.path("sourceCode").asText())
                .isEqualTo("console.log('day31 update');");

        Map<String, Object> executionRequest = new LinkedHashMap<>();
        executionRequest.put("language", "javascript");
        executionRequest.put("code", updatedProgram.path("sourceCode").asText());
        executionRequest.put("input", "");
        ResponseEntity<JsonNode> executed = exchange(
                HttpMethod.POST, "/api/execute", executionRequest, cookie);
        assertThat(executed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(executed.getBody().path("success").asBoolean()).isTrue();
        assertThat(executed.getBody().path("status").asText()).isEqualTo("SUCCESS");
        assertThat(executed.getBody().path("output").asText()).isEqualTo("day31 update\n");

        ResponseEntity<JsonNode> duplicated = exchangeWithoutBody(
                HttpMethod.POST, "/api/programs/" + id + "/duplicate", cookie);
        assertThat(duplicated.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode copy = duplicated.getBody();
        String copyId = copy.path("id").asText();
        assertThat(copyId).isNotBlank().isNotEqualTo(id);
        assertThat(copy.path("title").asText()).isEqualTo("Day 31 journey updated (copy)");
        assertThat(copy.path("sourceCode").asText())
                .isEqualTo("console.log('day31 update');");
        assertThat(copy.path("owner").asText()).isEqualTo(accountId);

        ResponseEntity<JsonNode> deleted = exchangeWithoutBody(
                HttpMethod.DELETE, "/api/programs/" + id, cookie);
        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(deleted.getHeaders().getAccessControlAllowOrigin())
                .isEqualTo(ALLOWED_ORIGIN);

        ResponseEntity<JsonNode> afterDelete = exchangeWithoutBody(
                HttpMethod.GET, "/api/programs", cookie);
        assertThat(afterDelete.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(afterDelete.getBody().size()).isEqualTo(1);
        assertThat(afterDelete.getBody().get(0).path("id").asText()).isEqualTo(copyId);

        ResponseEntity<JsonNode> loggedOut = exchangeWithoutBody(
                HttpMethod.POST, "/api/auth/logout", cookie);
        assertThat(loggedOut.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        String clearCookie = loggedOut.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(clearCookie)
                .isNotNull()
                .contains("polyglotmesh_token=")
                .contains("Max-Age=0")
                .contains("HttpOnly")
                .contains("SameSite=Lax");

        // The browser discards the cleared cookie; protected requests are anonymous again.
        assertThat(exchangeWithoutBody(HttpMethod.GET, "/api/auth/me", null)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchangeWithoutBody(HttpMethod.GET, "/api/programs", null)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private static Map<String, Object> programBody(
            String title, String description, String language, String sourceCode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("description", description);
        body.put("language", language);
        body.put("sourceCode", sourceCode);
        return body;
    }

    private ResponseEntity<JsonNode> exchangeWithoutBody(
            HttpMethod method, String path, String cookie) {
        return exchange(method, path, null, cookie);
    }

    private ResponseEntity<JsonNode> exchange(
            HttpMethod method, String path, Object body, String cookie) {
        HttpHeaders headers = new HttpHeaders();
        headers.setOrigin(ALLOWED_ORIGIN);
        if (cookie != null) {
            headers.add(HttpHeaders.COOKIE, cookie);
        }
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return restTemplate.exchange(
                path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }
}
