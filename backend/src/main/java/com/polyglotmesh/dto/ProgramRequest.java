package com.polyglotmesh.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body for {@code POST /api/programs} and {@code PUT /api/programs/{id}}.
 *
 * <p>There is deliberately no owner field: the owner is taken exclusively from
 * the authenticated account behind the request. Unknown JSON properties are
 * rejected globally, so a client cannot smuggle an {@code owner} or {@code id}
 * into a create or update.</p>
 *
 * @param title       program name; trimmed, non-blank and at most 120 characters
 * @param description optional description; trimmed, at most 1000 characters
 * @param language    recognised language id, e.g. {@code python}
 * @param sourceCode  program source; non-blank, at most 100,000 characters
 */
@Schema(description = "Create or update request for a saved program")
public record ProgramRequest(

        @Schema(
                description = "Program title, at most 120 characters",
                example = "Hello World",
                maxLength = MAX_TITLE_LENGTH,
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "must not be blank")
        @Size(max = MAX_TITLE_LENGTH,
                message = "must be at most " + MAX_TITLE_LENGTH + " characters")
        String title,

        @Schema(
                description = "Optional description, at most 1000 characters",
                example = "My first program",
                maxLength = MAX_DESCRIPTION_LENGTH,
                requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @Size(max = MAX_DESCRIPTION_LENGTH,
                message = "must be at most " + MAX_DESCRIPTION_LENGTH + " characters")
        String description,

        @Schema(
                description = """
                        Language identifier. One of java, python, javascript, ruby, c,
                        cpp, rust, go or r.
                        """,
                example = "java",
                allowableValues = {
                    "java", "python", "javascript", "ruby", "c", "cpp", "rust", "go", "r"
                },
                maxLength = MAX_LANGUAGE_LENGTH,
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "must not be blank")
        @Size(max = MAX_LANGUAGE_LENGTH,
                message = "must be at most " + MAX_LANGUAGE_LENGTH + " characters")
        String language,

        @Schema(
                description = "Program source code, at most 100,000 characters",
                example = "public class Main {}",
                maxLength = MAX_SOURCE_CODE_LENGTH,
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "must not be blank")
        @Size(max = MAX_SOURCE_CODE_LENGTH,
                message = "must be at most " + MAX_SOURCE_CODE_LENGTH + " characters")
        String sourceCode) {

    public static final int MAX_TITLE_LENGTH = 120;
    public static final int MAX_DESCRIPTION_LENGTH = 1_000;
    public static final int MAX_LANGUAGE_LENGTH = 32;
    public static final int MAX_SOURCE_CODE_LENGTH = 100_000;

    /** Trims title and description before validation, but preserves source whitespace. */
    public ProgramRequest {
        title = title == null ? null : title.trim();
        description = description == null ? "" : description.trim();
    }
}
