package com.polyglotmesh.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body of {@code POST /api/auth/login}.
 *
 * @param email    account address
 * @param password plaintext password, verified against the stored BCrypt hash
 */
@Schema(description = "Login credentials")
public record LoginRequest(

        @Schema(description = "Account email address", example = "ada@example.com",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "must not be blank")
        @Size(max = 254, message = "must be at most 254 characters")
        String email,

        @Schema(description = "Account password", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "must not be blank")
        @Size(max = 72, message = "must be at most 72 characters")
        String password) {
}
