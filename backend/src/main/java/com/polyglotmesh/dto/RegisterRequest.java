package com.polyglotmesh.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request body of {@code POST /api/auth/register}.
 *
 * @param email    account address; normalised to lower case
 * @param password at least 8 characters, including a letter and a digit
 */
@Schema(description = "New account details")
public record RegisterRequest(

        @Schema(description = "Account email address", example = "ada@example.com",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "must not be blank")
        @Email(message = "must be a valid email address")
        @Size(max = 254, message = "must be at most 254 characters")
        String email,

        @Schema(description = "Password, 8-72 characters with a letter and a digit",
                example = "correct-horse-9", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "must not be blank")
        @Size(min = 8, max = 72, message = "must be between 8 and 72 characters")
        @Pattern(
                regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$",
                message = "must contain at least one letter and one digit")
        String password) {

    /** Trims surrounding whitespace before bean validation so " a@b.com " is treated as an address. */
    public RegisterRequest {
        email = email == null ? null : email.trim();
    }
}
