package com.polyglotmesh.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import java.util.ArrayList;
import java.util.List;

/**
 * Authenticates the shared {@link TestRestTemplate} before each test method.
 *
 * <p>Since Day 29, {@code POST /api/execute} requires a valid JWT. Existing
 * end-to-end suites still exercise the real endpoint; they now register a test
 * account once per application context and send its token as a Bearer header.
 * Nothing is mocked and no authorization rule is disabled for tests.</p>
 *
 * <p>The account is created through the public registration endpoint. On the
 * second and later methods the address already exists, so the helper logs in
 * instead. Each application context has its own in-memory store, so the same
 * credentials are safe across suites.</p>
 */
public abstract class AuthenticatedApiTestSupport {

    private static final String TEST_EMAIL = "day29-integration@polyglotmesh.test";
    private static final String TEST_PASSWORD = "Day29Integration1";

    @Autowired
    protected TestRestTemplate restTemplate;

    private List<ClientHttpRequestInterceptor> previousInterceptors = List.of();

    @BeforeEach
    void authenticateTestRequests() {
        // Remember the interceptors so they can be restored after each test:
        // the TestRestTemplate bean is shared by every suite using the same
        // application context, and anonymous tests must not inherit a token.
        previousInterceptors =
                new ArrayList<>(restTemplate.getRestTemplate().getInterceptors());
        restTemplate.getRestTemplate().setInterceptors(List.of());
        String token = registerOrLogin();
        restTemplate.getRestTemplate().setInterceptors(List.of(
                (request, body, execution) -> {
                    request.getHeaders().setBearerAuth(token);
                    return execution.execute(request, body);
                }));
    }

    @AfterEach
    void restoreRestTemplateInterceptors() {
        restTemplate.getRestTemplate().setInterceptors(previousInterceptors);
    }

    private String registerOrLogin() {
        Map<String, String> credentials =
                Map.of("email", TEST_EMAIL, "password", TEST_PASSWORD);

        ResponseEntity<JsonNode> registration = restTemplate.postForEntity(
                "/api/auth/register", credentials, JsonNode.class);
        if (registration.getStatusCode() == HttpStatus.CREATED) {
            return tokenFrom(registration);
        }

        assertThat(registration.getStatusCode())
                .as("registration is expected to succeed or report an existing account")
                .isEqualTo(HttpStatus.CONFLICT);
        ResponseEntity<JsonNode> login = restTemplate.postForEntity(
                "/api/auth/login", credentials, JsonNode.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        return tokenFrom(login);
    }

    private static String tokenFrom(ResponseEntity<JsonNode> response) {
        String token = response.getBody() == null
                ? ""
                : response.getBody().path("token").asText("");
        assertThat(token).as("auth response must contain a token").isNotBlank();
        return token;
    }
}
