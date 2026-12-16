package com.polyglotmesh.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.polyglotmesh.config.JwtProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.userdetails.UserDetailsService;

/**
 * End-to-end authentication and authorization against the running application.
 *
 * <p>Covers registration, duplicate and validation errors, login, cookie flags,
 * the 401 contract on protected endpoints, valid/invalid/expired tokens, logout
 * and a real authorized execution.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9";

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void noDefaultInMemoryUserIsCreated() {
        assertThat(applicationContext.getBeanNamesForType(UserDetailsService.class))
                .isEmpty();
    }

    // ------------------------------------------------------------------
    // Registration
    // ------------------------------------------------------------------

    @Test
    void registerCreatesAccountSetsHttpOnlyCookieAndHidesSecrets() {
        String email = uniqueEmail("register");

        ResponseEntity<JsonNode> response = postJson(
                "/api/auth/register", credentials(email, PASSWORD), new HttpHeaders());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.path("token").asText()).isNotBlank();
        assertThat(body.path("tokenType").asText()).isEqualTo("Bearer");
        assertThat(body.path("expiresInSeconds").asLong()).isEqualTo(3600L);
        assertThat(body.path("user").path("email").asText()).isEqualTo(email);
        assertThat(body.path("user").path("id").asText()).isNotBlank();
        assertThat(body.has("password")).isFalse();
        assertThat(body.has("passwordHash")).isFalse();
        assertThat(body.toString()).doesNotContain(PASSWORD).doesNotContain("$2");

        String setCookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).isNotNull();
        assertThat(setCookie)
                .contains("polyglotmesh_token=" + body.path("token").asText())
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .contains("Path=/")
                .contains("Max-Age=3600");
    }

    @Test
    void duplicateRegistrationIsRejectedWithConflict() {
        String email = uniqueEmail("duplicate");
        assertThat(postJson("/api/auth/register", credentials(email, PASSWORD), new HttpHeaders())
                .getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<JsonNode> duplicate = postJson(
                "/api/auth/register",
                credentials("  " + email.toUpperCase() + "  ", "Another-pass-1"),
                new HttpHeaders());

        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(duplicate.getBody().path("status").asInt()).isEqualTo(409);
        assertThat(duplicate.getBody().path("message").asText())
                .isEqualTo("An account with this email already exists.");
        assertThat(duplicate.getBody().path("path").asText()).isEqualTo("/api/auth/register");
    }

    @Test
    void registrationRejectsInvalidEmailAndWeakPasswords() {
        assertThat(register(uniqueEmail("bad"), "not-an-email", PASSWORD).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(register(uniqueEmail("short"), uniqueEmail("short"), "short1").getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(register(uniqueEmail("letters"), uniqueEmail("letters"), "onlyletters")
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(register(uniqueEmail("digits"), uniqueEmail("digits"), "12345678")
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(register(uniqueEmail("long"), uniqueEmail("long"), "a".repeat(72) + "1")
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        // 41 characters but 81 UTF-8 bytes: BCrypt only reads 72 bytes, so reject.
        assertThat(register(uniqueEmail("utf8"), uniqueEmail("utf8"), "é".repeat(40) + "1")
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void registrationRejectsUnknownJsonFields() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", uniqueEmail("extra"));
        body.put("password", PASSWORD);
        body.put("admin", true);

        ResponseEntity<JsonNode> response = postJson("/api/auth/register", body, new HttpHeaders());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    // ------------------------------------------------------------------
    // Login
    // ------------------------------------------------------------------

    @Test
    void loginSucceedsAndIssuesCookie() {
        String email = uniqueEmail("login");
        assertThat(register(email, email, PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<JsonNode> login = postJson(
                "/api/auth/login",
                credentials("  " + email.toUpperCase() + "  ", PASSWORD),
                new HttpHeaders());

        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(login.getBody().path("token").asText()).isNotBlank();
        assertThat(login.getBody().path("user").path("email").asText()).isEqualTo(email);
        assertThat(login.getHeaders().getFirst(HttpHeaders.SET_COOKIE))
                .contains("polyglotmesh_token=")
                .contains("HttpOnly")
                .contains("SameSite=Lax");
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveTheSameUnauthorizedResponse() {
        String email = uniqueEmail("wrongpass");
        assertThat(register(email, email, PASSWORD).getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<JsonNode> wrongPassword = postJson(
                "/api/auth/login", credentials(email, "Wrong-Password-1"), new HttpHeaders());
        ResponseEntity<JsonNode> unknownEmail = postJson(
                "/api/auth/login", credentials(uniqueEmail("ghost"), PASSWORD), new HttpHeaders());
        // More than 72 UTF-8 bytes must be a plain 401, never an exception.
        ResponseEntity<JsonNode> longPassword = postJson(
                "/api/auth/login", credentials(email, "é".repeat(40) + "1"), new HttpHeaders());

        for (ResponseEntity<JsonNode> response :
                new ResponseEntity[] {wrongPassword, unknownEmail, longPassword}) {
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(response.getBody().path("status").asInt()).isEqualTo(401);
            assertThat(response.getBody().path("message").asText())
                    .isEqualTo("Invalid email or password.");
            assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE)).isNull();
        }
    }

    // ------------------------------------------------------------------
    // Authorization
    // ------------------------------------------------------------------

    @Test
    void executeRequiresAuthentication() {
        ResponseEntity<JsonNode> anonymous = execute(null, null);

        assertThat(anonymous.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        JsonNode error = anonymous.getBody();
        assertThat(error).isNotNull();
        assertThat(error.path("status").asInt()).isEqualTo(401);
        assertThat(error.path("error").asText()).isEqualTo("Unauthorized");
        assertThat(error.path("message").asText()).isEqualTo("Authentication required.");
        assertThat(error.path("path").asText()).isEqualTo("/api/execute");
    }

    @Test
    void executeWorksWithBearerTokenOrSessionCookie() {
        String email = uniqueEmail("execute");
        String token = register(email, email, PASSWORD).getBody().path("token").asText();

        ResponseEntity<JsonNode> bearer = execute("Bearer " + token, null);
        assertThat(bearer.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(bearer.getBody().path("status").asText()).isEqualTo("SUCCESS");
        assertThat(bearer.getBody().path("output").asText()).contains("authorized-run");

        ResponseEntity<JsonNode> cookie = execute(null, "polyglotmesh_token=" + token);
        assertThat(cookie.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cookie.getBody().path("output").asText()).contains("authorized-run");
    }

    @Test
    void currentUserRequiresValidAuthentication() {
        String email = uniqueEmail("me");
        String token = register(email, email, PASSWORD).getBody().path("token").asText();

        assertThat(getMe(new HttpHeaders()).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        HttpHeaders bearer = new HttpHeaders();
        bearer.setBearerAuth(token);
        ResponseEntity<JsonNode> me = getMe(bearer);
        assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(me.getBody().path("email").asText()).isEqualTo(email);
        assertThat(me.getBody().path("id").asText()).isNotBlank();
        assertThat(me.getBody().has("passwordHash")).isFalse();

        HttpHeaders cookie = new HttpHeaders();
        cookie.add(HttpHeaders.COOKIE, "polyglotmesh_token=" + token);
        ResponseEntity<JsonNode> meWithCookie = getMe(cookie);
        assertThat(meWithCookie.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(meWithCookie.getBody().path("email").asText()).isEqualTo(email);
    }

    @Test
    void malformedTamperedExpiredAndForeignTokensAreRejected() {
        String email = uniqueEmail("tokens");
        String valid = register(email, email, PASSWORD).getBody().path("token").asText();

        String[] parts = valid.split("\\.");
        char first = parts[2].charAt(0);
        parts[2] = (first == 'A' ? 'B' : 'A') + parts[2].substring(1);
        String tampered = String.join(".", parts);

        long nowSeconds = Instant.now().getEpochSecond();
        String expired = tokenSignedWithAppKey(email, nowSeconds - 120, nowSeconds - 60);
        String unknownUser = tokenSignedWithAppKey(
                "ghost@example.com", nowSeconds - 60, nowSeconds + 600);
        String wrongIssuer = Jwts.builder()
                .subject(email)
                .claim("uid", UUID.randomUUID().toString())
                .issuer("not-polyglotmesh")
                .issuedAt(Date.from(Instant.ofEpochSecond(nowSeconds - 60)))
                .expiration(Date.from(Instant.ofEpochSecond(nowSeconds + 600)))
                .signWith(appKey(), Jwts.SIG.HS256)
                .compact();

        for (String bad : new String[] {
                "not-a-jwt", "a.b.c", "Bearer", tampered, expired, unknownUser, wrongIssuer}) {
            HttpHeaders headers = new HttpHeaders();
            headers.set(HttpHeaders.AUTHORIZATION, "Bearer " + bad);
            assertThat(getMe(headers).getStatusCode())
                    .as("token '%s' must not authenticate /api/auth/me", bad)
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(execute("Bearer " + bad, null).getStatusCode())
                    .as("token '%s' must not authenticate /api/execute", bad)
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        // A bad token does not break public endpoints.
        HttpHeaders badHeader = new HttpHeaders();
        badHeader.setBearerAuth(tampered);
        ResponseEntity<JsonNode> languages = restTemplate.exchange(
                "/api/languages", HttpMethod.GET, new HttpEntity<>(badHeader), JsonNode.class);
        assertThat(languages.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void logoutClearsTheSessionCookie() {
        ResponseEntity<JsonNode> response = postJson(
                "/api/auth/logout", Map.of(), new HttpHeaders());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        String setCookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).isNotNull();
        assertThat(setCookie)
                .contains("polyglotmesh_token=;")
                .contains("Max-Age=0")
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .contains("Path=/");
    }

    @Test
    void oversizedAuthBodiesAreRejectedBeforeParsing() {
        Map<String, String> body = credentials(
                "a".repeat(1_100_000) + "@example.com", PASSWORD);

        ResponseEntity<JsonNode> response =
                postJson("/api/auth/register", body, new HttpHeaders());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(response.getBody().path("message").asText())
                .contains("1048576-byte limit");
    }

    @Test
    void authResponsesAllowTheConfiguredViteOriginWithCredentials() {
        HttpHeaders headers = new HttpHeaders();
        headers.setOrigin("http://localhost:5173");
        String email = uniqueEmail("cors");

        ResponseEntity<JsonNode> response = postJson(
                "/api/auth/register", credentials(email, PASSWORD), headers);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getAccessControlAllowOrigin())
                .isEqualTo("http://localhost:5173");
        assertThat(response.getHeaders().getAccessControlAllowCredentials()).isTrue();
    }

    @Test
    void publicEndpointsStayOpenAndUnknownPathsAreStillNotFound() {
        assertThat(restTemplate.getForEntity("/api/health", JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.getForEntity("/api/languages", JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(restTemplate.getForEntity("/actuator/health", JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        // Unknown API paths must return 404, not be hidden behind a misleading 401.
        ResponseEntity<JsonNode> missing = restTemplate.getForEntity("/api/not-a-real-endpoint",
                JsonNode.class);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String uniqueEmail(String prefix) {
        return prefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    private static Map<String, String> credentials(String email, String password) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("password", password);
        return body;
    }

    private ResponseEntity<JsonNode> register(String label, String email, String password) {
        return postJson("/api/auth/register", credentials(email, password), new HttpHeaders());
    }

    private ResponseEntity<JsonNode> postJson(
            String path, Object body, HttpHeaders headers) {
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(
                path, HttpMethod.POST, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private ResponseEntity<JsonNode> execute(String authorization, String cookie) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (authorization != null) {
            headers.set(HttpHeaders.AUTHORIZATION, authorization);
        }
        if (cookie != null) {
            headers.add(HttpHeaders.COOKIE, cookie);
        }
        Map<String, String> request = new LinkedHashMap<>();
        request.put("language", "javascript");
        request.put("code", "console.log('authorized-run');");
        request.put("input", "");
        return restTemplate.exchange(
                "/api/execute", HttpMethod.POST, new HttpEntity<>(request, headers), JsonNode.class);
    }

    private ResponseEntity<JsonNode> getMe(HttpHeaders headers) {
        return restTemplate.exchange(
                "/api/auth/me", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }

    private SecretKey appKey() {
        return Keys.hmacShaKeyFor(jwtProperties.secretBytes());
    }

    private String tokenSignedWithAppKey(String email, long issuedAtSeconds, long expiresAtSeconds) {
        return Jwts.builder()
                .subject(email)
                .claim("uid", UUID.randomUUID().toString())
                .issuer(jwtProperties.issuer())
                .issuedAt(Date.from(Instant.ofEpochSecond(issuedAtSeconds)))
                .expiration(Date.from(Instant.ofEpochSecond(expiresAtSeconds)))
                .signWith(appKey(), Jwts.SIG.HS256)
                .compact();
    }
}
