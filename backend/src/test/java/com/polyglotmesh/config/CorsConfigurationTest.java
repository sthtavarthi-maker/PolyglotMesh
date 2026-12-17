package com.polyglotmesh.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Verifies the CORS policy against the running application rather than by
 * inspecting configuration objects.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CorsConfigurationTest {

    private static final String VITE_DEV_ORIGIN = "http://localhost:5173";

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void allowsViteDevelopmentOrigin() {
        ResponseEntity<String> response =
                get("/api/health", VITE_DEV_ORIGIN);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getAccessControlAllowOrigin())
                .isEqualTo(VITE_DEV_ORIGIN);
        assertThat(response.getHeaders().getAccessControlAllowCredentials()).isTrue();
    }

    @Test
    void allowsPreflightRequestFromViteDevelopmentOrigin() {
        ResponseEntity<String> response = preflight(
                "/api/health", VITE_DEV_ORIGIN, HttpMethod.POST, List.of("content-type"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getAccessControlAllowOrigin())
                .isEqualTo(VITE_DEV_ORIGIN);
        assertThat(response.getHeaders().getAccessControlAllowCredentials()).isTrue();
        assertThat(response.getHeaders().getAccessControlAllowMethods())
                .contains(HttpMethod.POST);
    }

    @Test
    void allowsProgramUpdateAndDeletePreflightRequestsFromAllowedOrigin() {
        for (HttpMethod method : List.of(HttpMethod.PUT, HttpMethod.DELETE)) {
            ResponseEntity<String> response = preflight(
                    "/api/programs/example-id",
                    VITE_DEV_ORIGIN,
                    method,
                    List.of("content-type"));

            assertThat(response.getStatusCode()).as("preflight for %s", method)
                    .isEqualTo(HttpStatus.OK);
            assertThat(response.getHeaders().getAccessControlAllowOrigin())
                    .isEqualTo(VITE_DEV_ORIGIN);
            assertThat(response.getHeaders().getAccessControlAllowCredentials()).isTrue();
            assertThat(response.getHeaders().getAccessControlAllowMethods())
                    .contains(HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT,
                            HttpMethod.DELETE, HttpMethod.OPTIONS);
            assertThat(response.getHeaders().getAccessControlAllowHeaders())
                    .anyMatch(header -> header.equalsIgnoreCase("content-type"));
        }
    }

    @Test
    void rejectsPreflightForAnUnsupportedMethod() {
        ResponseEntity<String> response = preflight(
                "/api/programs/example-id",
                VITE_DEV_ORIGIN,
                HttpMethod.PATCH,
                List.of("content-type"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isNull();
        assertThat(response.getHeaders().getAccessControlAllowMethods()).isEmpty();
    }

    @Test
    void rejectsPreflightFromUnknownOrigin() {
        ResponseEntity<String> response = preflight(
                "/api/programs/example-id",
                "http://untrusted.example",
                HttpMethod.PUT,
                List.of("content-type"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isNull();
        assertThat(response.getHeaders().getAccessControlAllowMethods()).isEmpty();
    }

    @Test
    void exposesTheRequestIdHeaderToAllowedOrigin() {
        ResponseEntity<String> response = get("/api/health", VITE_DEV_ORIGIN);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getAccessControlExposeHeaders())
                .contains("X-Request-Id");
    }

    @Test
    void rejectsUnknownOrigin() {
        ResponseEntity<String> response =
                get("/api/health", "http://untrusted.example");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isNull();
        // Spring writes "false" rather than omitting the header for a rejected origin.
        assertThat(response.getHeaders().getAccessControlAllowCredentials()).isFalse();
    }

    private ResponseEntity<String> preflight(
            String path, String origin, HttpMethod method, List<String> requestedHeaders) {
        HttpHeaders headers = new HttpHeaders();
        headers.setOrigin(origin);
        headers.setAccessControlRequestMethod(method);
        headers.setAccessControlRequestHeaders(requestedHeaders);
        return restTemplate.exchange(
                path, HttpMethod.OPTIONS, new HttpEntity<>(headers), String.class);
    }

    private ResponseEntity<String> get(String path, String origin) {
        HttpHeaders headers = new HttpHeaders();
        headers.setOrigin(origin);
        return restTemplate.exchange(
                path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }
}
