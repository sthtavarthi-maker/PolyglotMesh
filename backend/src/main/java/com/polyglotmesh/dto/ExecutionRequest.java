package com.polyglotmesh.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body of {@code POST /api/execute}.
 *
 * <p>Limits are deliberately enforced at the API boundary: source code and
 * standard input are attacker-controlled, so oversized payloads are rejected
 * before they reach any executor.</p>
 *
 * @param language known language id, e.g. {@code javascript}
 * @param code     program source; must not be blank
 * @param input    standard input for the program; null is treated as empty
 */
@Schema(description = "One execution request")
public record ExecutionRequest(

        @Schema(
                description = """
                        Language identifier. java, python, javascript, c, cpp, rust, go and r
                        execute for real when their runtime or toolchain is present; ruby is
                        recognised but returns 501.
                        """,
                example = "javascript",
                allowableValues = {
                    "java", "python", "javascript", "ruby", "c", "cpp", "rust", "go", "r"
                },
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "must not be blank")
        @Size(max = MAX_LANGUAGE_LENGTH, message = "must be at most " + MAX_LANGUAGE_LENGTH + " characters")
        String language,

        @Schema(
                description = "Program source code, at most 100,000 characters",
                example = "console.log('Hello PolyglotMesh');",
                maxLength = MAX_CODE_LENGTH,
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "must not be blank")
        @Size(max = MAX_CODE_LENGTH, message = "must be at most " + MAX_CODE_LENGTH + " characters")
        String code,

        @Schema(
                description = """
                        Standard input delivered to the program. Use the language's usual reader
                        (readLine/readAll for JavaScript, input/sys.stdin for Python, Scanner or
                        System.in for Java). Null is treated as empty.
                        """,
                example = "",
                maxLength = MAX_INPUT_LENGTH,
                requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @Size(max = MAX_INPUT_LENGTH, message = "must be at most " + MAX_INPUT_LENGTH + " characters")
        String input) {

    public static final int MAX_LANGUAGE_LENGTH = 32;
    public static final int MAX_CODE_LENGTH = 100_000;
    public static final int MAX_INPUT_LENGTH = 10_000;

    /** Standard input, never null for executors. */
    public String inputOrEmpty() {
        return input == null ? "" : input;
    }
}
