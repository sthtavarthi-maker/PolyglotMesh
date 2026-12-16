package com.polyglotmesh.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Covers the request-size guard's early 413 response.
 *
 * <p>The guard runs before Spring MVC, so it must add the CORS headers itself;
 * otherwise a browser blocks the error and the client cannot read the
 * {@code ApiError} body.</p>
 */
class RequestSizeLimitFilterTest {

    private static final String VITE_ORIGIN = "http://localhost:5173";
    private static final int MAX_BYTES = 64;

    @Test
    void oversizedBodyFromAllowedOriginKeepsTheResponseReadable() throws Exception {
        RequestSizeLimitFilter filter = filter();
        MockHttpServletRequest request = oversizedRequest();
        request.addHeader(HttpHeaders.ORIGIN, VITE_ORIGIN);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                chainCalled.set(true));

        assertThat(chainCalled).isFalse();
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
                .isEqualTo(VITE_ORIGIN);
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS))
                .isEqualTo("true");
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS))
                .isEqualTo("X-Request-Id");
        assertThat(response.getHeader(HttpHeaders.VARY)).contains(HttpHeaders.ORIGIN);
        assertThat(response.getContentAsString()).contains("64-byte limit");
    }

    @Test
    void oversizedAuthRequestIsRejectedBeforeParsing() throws Exception {
        RequestSizeLimitFilter filter = filter();
        MockHttpServletRequest request =
                new MockHttpServletRequest("POST", "/api/auth/register");
        request.setContentType("application/json");
        request.setContent(("{\"email\":\"" + "a".repeat(MAX_BYTES) + "\"}")
                .getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                chainCalled.set(true));

        assertThat(chainCalled).isFalse();
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentAsString()).contains("64-byte limit");
    }

    @Test
    void unguardedEndpointsAreNotBufferedOrLimited() throws Exception {
        RequestSizeLimitFilter filter = filter();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/other");
        request.setContentType("application/json");
        request.setContent(("{\"value\":\"" + "x".repeat(MAX_BYTES) + "\"}")
                .getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                chainCalled.set(true));

        assertThat(chainCalled).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void oversizedProgramBodiesAreRejectedBeforeParsing() throws Exception {
        byte[] oversized = ("{\"title\":\"" + "x".repeat(MAX_BYTES) + "\"}")
                .getBytes(StandardCharsets.UTF_8);

        for (String[] endpoint : new String[][] {
                {"POST", "/api/programs"},
                {"PUT", "/api/programs/abc"},
                {"POST", "/api/programs/abc/duplicate"}
        }) {
            MockHttpServletRequest request =
                    new MockHttpServletRequest(endpoint[0], endpoint[1]);
            request.setContentType("application/json");
            request.setContent(oversized);
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean();

            filter().doFilter(request, response, (servletRequest, servletResponse) ->
                    chainCalled.set(true));

            assertThat(chainCalled).as("%s %s", endpoint[0], endpoint[1]).isFalse();
            assertThat(response.getStatus()).isEqualTo(413);
            assertThat(response.getContentAsString()).contains("64-byte limit");
        }
    }

    @Test
    void programReadsAndSmallWritesAreNotBuffered() throws Exception {
        for (String[] endpoint : new String[][] {
                {"GET", "/api/programs"},
                {"GET", "/api/programs/abc"},
                {"DELETE", "/api/programs/abc"},
                {"POST", "/api/programs/abc"}
        }) {
            MockHttpServletRequest request =
                    new MockHttpServletRequest(endpoint[0], endpoint[1]);
            request.setContentType("application/json");
            request.setContent(("{\"value\":\"" + "x".repeat(MAX_BYTES) + "\"}")
                    .getBytes(StandardCharsets.UTF_8));
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean();

            filter().doFilter(request, response, (servletRequest, servletResponse) ->
                    chainCalled.set(true));

            assertThat(chainCalled).as("%s %s", endpoint[0], endpoint[1]).isTrue();
        }
    }

    @Test
    void oversizedBodyFromUnknownOriginGetsNoAllowOriginHeader() throws Exception {
        RequestSizeLimitFilter filter = filter();
        MockHttpServletRequest request = oversizedRequest();
        request.addHeader(HttpHeaders.ORIGIN, "http://untrusted.example");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (servletRequest, servletResponse) -> {
        });

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isNull();
        assertThat(response.getHeader(HttpHeaders.VARY)).contains(HttpHeaders.ORIGIN);
    }

    @Test
    void bodyWithinTheLimitReachesTheFilterChain() throws Exception {
        RequestSizeLimitFilter filter = filter();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/execute");
        request.setContentType("application/json");
        request.setContent("{\"language\":\"javascript\",\"code\":\"1\"}"
                .getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                chainCalled.set(true));

        assertThat(chainCalled).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    private static RequestSizeLimitFilter filter() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        return new RequestSizeLimitFilter(objectMapper, MAX_BYTES, VITE_ORIGIN);
    }

    private static MockHttpServletRequest oversizedRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/execute");
        request.setContentType("application/json");
        request.setContent(("{\"language\":\"javascript\",\"code\":\""
                + "x".repeat(MAX_BYTES) + "\"}").getBytes(StandardCharsets.UTF_8));
        return request;
    }
}
