package com.polyglotmesh.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.polyglotmesh.dto.ProgramRequest;
import com.polyglotmesh.model.Program;
import com.polyglotmesh.repository.ProgramRepository;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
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
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * End-to-end Day 30 program-management tests against the real application,
 * Spring Security, controllers, service and JDBC repository.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "polyglotmesh.graalvm.setup-timeout=180s",
            "polyglotmesh.execution.rate-limit-enabled=false"
        })
class ProgramIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9";

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private record Account(String email, String token, String id) {
    }

    // ------------------------------------------------------------------
    // Authentication and ownership boundaries
    // ------------------------------------------------------------------

    @Test
    void anonymousRequestsAreRejectedWithUniform401() {
        String id = UUID.randomUUID().toString();
        Map<String, Object> body = programBody("Anonymous", "", "javascript", "console.log(1)");

        assertUnauthorized(exchange(HttpMethod.GET, "/api/programs", null, null));
        assertUnauthorized(exchange(HttpMethod.POST, "/api/programs", body, null));
        assertUnauthorized(exchange(HttpMethod.GET, "/api/programs/" + id, null, null));
        assertUnauthorized(exchange(HttpMethod.PUT, "/api/programs/" + id, body, null));
        assertUnauthorized(exchange(HttpMethod.DELETE, "/api/programs/" + id, null, null));
        assertUnauthorized(exchange(HttpMethod.POST, "/api/programs/" + id + "/duplicate", null, null));
    }

    @Test
    void invalidTokenIsRejected() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("not-a-valid-jwt");
        ResponseEntity<JsonNode> response = exchange(
                HttpMethod.GET, "/api/programs", null, headers);
        assertUnauthorized(response);
    }

    @Test
    void crossUserReadUpdateDeleteAndDuplicateReturnSafeNotFound() {
        Account alice = register("alice");
        Account bob = register("bob");
        JsonNode original = create(alice, programBody(
                "Alice secret", "private", "python", "print('secret')")).getBody();
        String id = original.path("id").asText();

        ResponseEntity<JsonNode> bobRead = exchange(
                HttpMethod.GET, "/api/programs/" + id, null, auth(bob));
        ResponseEntity<JsonNode> bobUpdate = exchange(
                HttpMethod.PUT,
                "/api/programs/" + id,
                programBody("Hijacked", "", "javascript", "console.log('hijacked')"),
                auth(bob));
        ResponseEntity<JsonNode> bobDelete = exchange(
                HttpMethod.DELETE, "/api/programs/" + id, null, auth(bob));
        ResponseEntity<JsonNode> bobDuplicate = exchange(
                HttpMethod.POST, "/api/programs/" + id + "/duplicate", null, auth(bob));

        for (ResponseEntity<JsonNode> response
                : List.of(bobRead, bobUpdate, bobDelete, bobDuplicate)) {
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(response.getBody().path("status").asInt()).isEqualTo(404);
            assertThat(response.getBody().path("message").asText())
                    .isEqualTo("Program not found.");
            assertThat(response.getBody().path("path").asText()).startsWith("/api/programs/");
        }

        // Bob's list never exposes Alice's program.
        ResponseEntity<JsonNode> bobList = exchange(
                HttpMethod.GET, "/api/programs", null, auth(bob));
        assertThat(bobList.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(bobList.getBody().size()).isZero();

        // Alice's program is unchanged.
        ResponseEntity<JsonNode> aliceRead = exchange(
                HttpMethod.GET, "/api/programs/" + id, null, auth(alice));
        assertThat(aliceRead.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(aliceRead.getBody().path("title").asText()).isEqualTo("Alice secret");
        assertThat(aliceRead.getBody().path("sourceCode").asText())
                .isEqualTo("print('secret')");
    }

    // ------------------------------------------------------------------
    // Create, retrieve and list
    // ------------------------------------------------------------------

    @Test
    void createAndGetProgramReturnsSavedFieldsAndSanitisedInput() {
        Account account = register("create");
        String code = "public class Main {\n    public static void main(String[] args) {}\n}\n";

        ResponseEntity<JsonNode> created = create(account, programBody(
                "  Hello World  ", "  My first program  ", "java", code));

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = created.getBody();
        assertThat(body).isNotNull();
        UUID id = UUID.fromString(body.path("id").asText());
        assertThat(body.path("title").asText()).isEqualTo("Hello World");
        assertThat(body.path("description").asText()).isEqualTo("My first program");
        assertThat(body.path("sourceCode").asText()).isEqualTo(code);
        assertThat(body.path("language").asText()).isEqualTo("java");
        assertThat(body.path("owner").asText()).isEqualTo(account.id());
        Instant createdAt = Instant.parse(body.path("createdAt").asText());
        Instant updatedAt = Instant.parse(body.path("updatedAt").asText());
        assertThat(updatedAt).isEqualTo(createdAt);

        ResponseEntity<JsonNode> fetched = exchange(
                HttpMethod.GET, "/api/programs/" + id, null, auth(account));
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody()).isEqualTo(body);

        // Description is optional on create.
        ResponseEntity<JsonNode> withoutDescription = create(account, programBody(
                "No description", null, "python", "print(1)"));
        assertThat(withoutDescription.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(withoutDescription.getBody().path("description").asText()).isEmpty();
    }

    @Test
    void listReturnsOnlyOwnProgramsNewestFirst() {
        Account alice = register("list-alice");
        Account bob = register("list-bob");

        String firstId = create(alice, programBody(
                "First", "", "javascript", "console.log(1)")).getBody().path("id").asText();
        String secondId = create(alice, programBody(
                "Second", "", "python", "print(2)")).getBody().path("id").asText();
        create(bob, programBody("Bob only", "", "java", "class Main {}"));

        // Update the first program so it becomes the most recently changed.
        ResponseEntity<JsonNode> updated = exchange(
                HttpMethod.PUT,
                "/api/programs/" + firstId,
                programBody("First updated", "changed", "javascript", "console.log(2)"),
                auth(alice));
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<JsonNode> list = exchange(
                HttpMethod.GET, "/api/programs", null, auth(alice));
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(list.getBody().size()).isEqualTo(2);
        assertThat(list.getBody().get(0).path("id").asText()).isEqualTo(firstId);
        assertThat(list.getBody().get(0).path("title").asText()).isEqualTo("First updated");
        assertThat(list.getBody().get(1).path("id").asText()).isEqualTo(secondId);
        assertThat(list.getBody().toString()).doesNotContain("Bob only");

        ResponseEntity<JsonNode> bobList = exchange(
                HttpMethod.GET, "/api/programs", null, auth(bob));
        assertThat(bobList.getBody().size()).isEqualTo(1);
        assertThat(bobList.getBody().get(0).path("title").asText()).isEqualTo("Bob only");
    }

    // ------------------------------------------------------------------
    // Update and delete
    // ------------------------------------------------------------------

    @Test
    void updateChangesEditableFieldsAndRefreshesUpdatedAtWithoutDuplicating() {
        Account account = register("update");
        JsonNode created = create(account, programBody(
                "Draft", "old description", "java", "class Main {}")).getBody();
        String id = created.path("id").asText();
        Instant createdAt = Instant.parse(created.path("createdAt").asText());
        Instant previousUpdatedAt = Instant.parse(created.path("updatedAt").asText());

        ResponseEntity<JsonNode> updated = exchange(
                HttpMethod.PUT,
                "/api/programs/" + id,
                programBody("Updated", "new description", "Python", "print('updated')"),
                auth(account));

        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = updated.getBody();
        assertThat(body.path("id").asText()).isEqualTo(id);
        assertThat(body.path("owner").asText()).isEqualTo(account.id());
        assertThat(body.path("title").asText()).isEqualTo("Updated");
        assertThat(body.path("description").asText()).isEqualTo("new description");
        assertThat(body.path("sourceCode").asText()).isEqualTo("print('updated')");
        assertThat(body.path("language").asText()).isEqualTo("python");
        assertThat(Instant.parse(body.path("createdAt").asText())).isEqualTo(createdAt);
        assertThat(Instant.parse(body.path("updatedAt").asText()))
                .isAfter(previousUpdatedAt);

        ResponseEntity<JsonNode> list = exchange(
                HttpMethod.GET, "/api/programs", null, auth(account));
        assertThat(list.getBody().size()).isEqualTo(1);
        assertThat(list.getBody().get(0).path("title").asText()).isEqualTo("Updated");
    }

    @Test
    void deleteRemovesOwnedProgramAndRejectsRepeatedDeletion() {
        Account account = register("delete");
        String id = create(account, programBody(
                "To delete", "", "javascript", "console.log(1)")).getBody().path("id").asText();

        ResponseEntity<JsonNode> deleted = exchange(
                HttpMethod.DELETE, "/api/programs/" + id, null, auth(account));
        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertNotFound(exchange(HttpMethod.GET, "/api/programs/" + id, null, auth(account)));
        assertNotFound(exchange(HttpMethod.DELETE, "/api/programs/" + id, null, auth(account)));

        ResponseEntity<JsonNode> list = exchange(
                HttpMethod.GET, "/api/programs", null, auth(account));
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(list.getBody().size()).isZero();
    }

    @Test
    void missingAndMalformedIdsReturnNotFound() {
        Account account = register("missing");
        String missingId = UUID.randomUUID().toString();
        Map<String, Object> body = programBody("Body", "", "javascript", "console.log(1)");

        assertNotFound(exchange(HttpMethod.GET, "/api/programs/" + missingId, null, auth(account)));
        assertNotFound(exchange(HttpMethod.PUT, "/api/programs/" + missingId, body, auth(account)));
        assertNotFound(exchange(HttpMethod.DELETE, "/api/programs/" + missingId, null, auth(account)));
        assertNotFound(exchange(HttpMethod.POST, "/api/programs/" + missingId + "/duplicate", null, auth(account)));

        assertNotFound(exchange(HttpMethod.GET, "/api/programs/not-a-uuid", null, auth(account)));
    }

    // ------------------------------------------------------------------
    // Duplicate
    // ------------------------------------------------------------------

    @Test
    void duplicateCreatesAnIndependentCopyWithDistinguishableTitle() {
        Account account = register("duplicate");
        JsonNode original = create(account, programBody(
                "Original", "shared description", "c", "int main() { return 0; }")).getBody();
        String originalId = original.path("id").asText();

        ResponseEntity<JsonNode> duplicated = exchange(
                HttpMethod.POST,
                "/api/programs/" + originalId + "/duplicate",
                null,
                auth(account));

        assertThat(duplicated.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode copy = duplicated.getBody();
        String copyId = copy.path("id").asText();
        assertThat(copyId).isNotBlank().isNotEqualTo(originalId);
        assertThat(copy.path("title").asText()).isEqualTo("Original (copy)");
        assertThat(copy.path("description").asText()).isEqualTo("shared description");
        assertThat(copy.path("sourceCode").asText()).isEqualTo(original.path("sourceCode").asText());
        assertThat(copy.path("language").asText()).isEqualTo("c");
        assertThat(copy.path("owner").asText()).isEqualTo(account.id());
        assertThat(copy.path("createdAt").asText()).isNotBlank();
        assertThat(copy.path("updatedAt").asText()).isNotBlank();

        // The copy is independently editable; the original stays intact.
        ResponseEntity<JsonNode> updatedCopy = exchange(
                HttpMethod.PUT,
                "/api/programs/" + copyId,
                programBody("Edited copy", "copy only", "cpp", "int main() { return 1; }"),
                auth(account));
        assertThat(updatedCopy.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<JsonNode> originalAfter = exchange(
                HttpMethod.GET, "/api/programs/" + originalId, null, auth(account));
        assertThat(originalAfter.getBody().path("title").asText()).isEqualTo("Original");
        assertThat(originalAfter.getBody().path("language").asText()).isEqualTo("c");
        assertThat(originalAfter.getBody().path("sourceCode").asText())
                .isEqualTo("int main() { return 0; }");
    }

    @Test
    void duplicateTitleStaysWithinTheTitleLimit() {
        Account account = register("long-title-duplicate");
        String longTitle = "x".repeat(ProgramRequest.MAX_TITLE_LENGTH);
        JsonNode original = create(account, programBody(
                longTitle, "", "javascript", "console.log(1)")).getBody();

        ResponseEntity<JsonNode> duplicated = exchange(
                HttpMethod.POST,
                "/api/programs/" + original.path("id").asText() + "/duplicate",
                null,
                auth(account));

        assertThat(duplicated.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String title = duplicated.getBody().path("title").asText();
        assertThat(title).hasSizeLessThanOrEqualTo(ProgramRequest.MAX_TITLE_LENGTH);
        assertThat(title).endsWith(" (copy)");
    }

    // ------------------------------------------------------------------
    // Validation and malformed requests
    // ------------------------------------------------------------------

    @Test
    void validationRejectsEmptyTitlesInvalidLanguagesAndOversizedSource() {
        Account account = register("validation");

        assertBadRequest(
                create(account, programBody("   ", "", "javascript", "console.log(1)")),
                "title must not be blank");
        assertBadRequest(
                create(account, programBody("x".repeat(121), "", "javascript", "console.log(1)")),
                "title must be at most 120 characters");
        assertBadRequest(
                create(account, programBody("Title", "d".repeat(1001), "javascript", "console.log(1)")),
                "description must be at most 1000 characters");
        assertBadRequest(
                create(account, programBody("Title", "", "javascript", "   \n  ")),
                "sourceCode must not be blank");
        assertBadRequest(
                create(account, programBody("Title", "", "javascript", "x".repeat(100_001))),
                "sourceCode must be at most 100000 characters");
        assertBadRequest(
                create(account, programBody("Title", "", "cobol", "DISPLAY 'HI'")),
                "Unknown language 'cobol'");
        assertBadRequest(
                create(account, programBody("Title", "", "   ", "console.log(1)")),
                "language must not be blank");

        // Missing fields and malformed JSON use the uniform ApiError shape.
        Map<String, Object> missingTitle = new LinkedHashMap<>();
        missingTitle.put("language", "javascript");
        missingTitle.put("sourceCode", "console.log(1)");
        assertBadRequest(create(account, missingTitle), "title");

        ResponseEntity<JsonNode> malformed = exchange(
                HttpMethod.POST,
                "/api/programs",
                "{\"title\":",
                auth(account));
        assertBadRequest(malformed, "Malformed or missing JSON request body.");

        // Unknown fields such as a client-supplied owner are rejected.
        Map<String, Object> withOwner = programBody(
                "Owned by client?", "", "javascript", "console.log(1)");
        withOwner.put("owner", UUID.randomUUID().toString());
        ResponseEntity<JsonNode> ownerRejected = exchange(
                HttpMethod.POST, "/api/programs", withOwner, auth(account));
        assertThat(ownerRejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<JsonNode> list = exchange(
                HttpMethod.GET, "/api/programs", null, auth(account));
        assertThat(list.getBody().size()).isZero();
    }

    @Test
    void updateRejectsInvalidPayloadAndCannotChangeOwner() {
        Account alice = register("update-validation-alice");
        Account bob = register("update-validation-bob");
        String id = create(alice, programBody(
                "Stable", "", "javascript", "console.log(1)")).getBody().path("id").asText();

        assertBadRequest(
                exchange(HttpMethod.PUT, "/api/programs/" + id,
                        programBody("", "", "javascript", "console.log(1)"), auth(alice)),
                "title must not be blank");
        assertBadRequest(
                exchange(HttpMethod.PUT, "/api/programs/" + id,
                        programBody("Title", "", "cobol", "console.log(1)"), auth(alice)),
                "Unknown language 'cobol'");

        Map<String, Object> withOwner = programBody(
                "Hijack", "", "javascript", "console.log(1)");
        withOwner.put("owner", bob.id());
        ResponseEntity<JsonNode> ownerRejected = exchange(
                HttpMethod.PUT, "/api/programs/" + id, withOwner, auth(alice));
        assertThat(ownerRejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<JsonNode> unchanged = exchange(
                HttpMethod.GET, "/api/programs/" + id, null, auth(alice));
        assertThat(unchanged.getBody().path("title").asText()).isEqualTo("Stable");
        assertThat(unchanged.getBody().path("owner").asText()).isEqualTo(alice.id());
    }

    @Test
    void sqlInjectionPayloadIsStoredAsLiteralData() {
        Account account = register("injection");
        String title = "x'); DROP TABLE programs; --";
        String source = "console.log(\"'); DELETE FROM programs; --\");";

        ResponseEntity<JsonNode> created = create(account, programBody(
                title, "'; SELECT * FROM programs; --", "javascript", source));
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody().path("title").asText()).isEqualTo(title);
        assertThat(created.getBody().path("sourceCode").asText()).isEqualTo(source);

        // The table still exists and the row round-trips verbatim.
        ResponseEntity<JsonNode> list = exchange(
                HttpMethod.GET, "/api/programs", null, auth(account));
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(list.getBody().size()).isEqualTo(1);
        assertThat(list.getBody().get(0).path("sourceCode").asText()).isEqualTo(source);
    }

    // ------------------------------------------------------------------
    // Database persistence
    // ------------------------------------------------------------------

    @Test
    void createdProgramIsPersistedInTheDatabaseAndReadableByAFreshRepository() {
        Account account = register("persistence");
        String code = "print('persisted')";
        JsonNode created = create(account, programBody(
                "Persistent", "database row", "python", code)).getBody();
        String id = created.path("id").asText();

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT title, description, source_code, language, owner_id "
                        + "FROM programs WHERE id = ?",
                id);
        assertThat(row.get("TITLE")).isEqualTo("Persistent");
        assertThat(row.get("DESCRIPTION")).isEqualTo("database row");
        assertThat(String.valueOf(row.get("SOURCE_CODE"))).isEqualTo(code);
        assertThat(row.get("LANGUAGE")).isEqualTo("python");
        assertThat(row.get("OWNER_ID")).isEqualTo(account.id());

        // A newly constructed repository instance reads the committed row from
        // JDBC instead of any in-memory service state.
        ProgramRepository freshRepository = new ProgramRepository(jdbcTemplate);
        Program fromDatabase = freshRepository
                .findByIdAndOwner(UUID.fromString(id), UUID.fromString(account.id()))
                .orElseThrow();
        assertThat(fromDatabase.title()).isEqualTo("Persistent");
        assertThat(fromDatabase.sourceCode()).isEqualTo(code);
        assertThat(fromDatabase.owner().toString()).isEqualTo(account.id());
        assertThat(fromDatabase.language().id()).isEqualTo("python");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Account register(String prefix) {
        String email = prefix + "-" + UUID.randomUUID() + "@polyglotmesh.test";
        ResponseEntity<JsonNode> response = restTemplate.postForEntity(
                "/api/auth/register",
                Map.of("email", email, "password", PASSWORD),
                JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = response.getBody();
        assertThat(body).isNotNull();
        return new Account(
                email,
                body.path("token").asText(),
                body.path("user").path("id").asText());
    }

    private HttpHeaders auth(Account account) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(account.token());
        return headers;
    }

    private static Map<String, Object> programBody(
            String title, String description, String language, String sourceCode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        if (description != null) {
            body.put("description", description);
        }
        body.put("language", language);
        body.put("sourceCode", sourceCode);
        return body;
    }

    private ResponseEntity<JsonNode> create(Account account, Map<String, Object> body) {
        return exchange(HttpMethod.POST, "/api/programs", body, auth(account));
    }

    private ResponseEntity<JsonNode> exchange(
            HttpMethod method, String path, Object body, HttpHeaders headers) {
        HttpHeaders requestHeaders = new HttpHeaders();
        if (headers != null) {
            requestHeaders.putAll(headers);
        }
        if (body != null) {
            requestHeaders.setContentType(MediaType.APPLICATION_JSON);
        }
        return restTemplate.exchange(
                path, method, new HttpEntity<>(body, requestHeaders), JsonNode.class);
    }

    private static void assertUnauthorized(ResponseEntity<JsonNode> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody().path("status").asInt()).isEqualTo(401);
        assertThat(response.getBody().path("message").asText())
                .isEqualTo("Authentication required.");
    }

    private static void assertNotFound(ResponseEntity<JsonNode> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().path("status").asInt()).isEqualTo(404);
        assertThat(response.getBody().path("message").asText())
                .isEqualTo("Program not found.");
    }

    private static void assertBadRequest(ResponseEntity<JsonNode> response, String messagePart) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().path("status").asInt()).isEqualTo(400);
        assertThat(response.getBody().path("message").asText()).contains(messagePart);
    }
}
