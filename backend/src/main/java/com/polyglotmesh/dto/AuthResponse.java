package com.polyglotmesh.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Response of register and login.
 *
 * <p>Browser clients use the HttpOnly cookie set by the same response and never
 * read this token. It is also returned here so non-browser API clients (and
 * test harnesses) can send it as {@code Authorization: Bearer <token>}.</p>
 *
 * @param token            signed JWT
 * @param tokenType        always {@code Bearer}
 * @param expiresInSeconds remaining lifetime of the token
 * @param user             public account view
 */
@Schema(description = "Authentication result")
public record AuthResponse(
        String token,
        String tokenType,
        long expiresInSeconds,
        UserResponse user) {

    public static AuthResponse bearer(String token, long expiresInSeconds, UserResponse user) {
        return new AuthResponse(token, "Bearer", expiresInSeconds, user);
    }
}
