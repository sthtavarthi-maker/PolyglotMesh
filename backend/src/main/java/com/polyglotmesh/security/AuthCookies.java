package com.polyglotmesh.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * Issues and clears the browser session cookie.
 *
 * <p>The JWT lives in an HttpOnly cookie so browser JavaScript (and any XSS that
 * manages to run) cannot read it. {@code SameSite=Lax} keeps it off cross-site
 * POST/PUT requests, which is the CSRF mitigation relied on here. {@code Secure}
 * is set whenever the request itself arrived over HTTPS. The production profile
 * trusts X-Forwarded-Proto only behind the documented private reverse proxy, so
 * HTTPS deployments receive the Secure flag through the proxy.</p>
 */
public final class AuthCookies {

    public static final String NAME = "polyglotmesh_token";

    private static final String PATH = "/";

    private AuthCookies() {
    }

    public static void write(
            HttpServletRequest request,
            HttpServletResponse response,
            String token,
            long maxAgeSeconds) {
        response.addHeader(HttpHeaders.SET_COOKIE, base(request)
                .value(token)
                .maxAge(Duration.ofSeconds(maxAgeSeconds))
                .build()
                .toString());
    }

    public static void clear(HttpServletRequest request, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, base(request)
                .value("")
                .maxAge(0)
                .build()
                .toString());
    }

    private static ResponseCookie.ResponseCookieBuilder base(HttpServletRequest request) {
        return ResponseCookie.from(NAME)
                .httpOnly(true)
                .secure(request.isSecure())
                .sameSite("Lax")
                .path(PATH);
    }
}
