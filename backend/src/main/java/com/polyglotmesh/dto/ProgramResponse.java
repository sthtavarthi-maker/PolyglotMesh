package com.polyglotmesh.dto;

import com.polyglotmesh.model.Program;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** Public representation of a saved program. */
@Schema(description = "A saved program owned by the authenticated account")
public record ProgramResponse(

        @Schema(description = "Program identifier", example = "6a7c9e1e-5b0f-4f6e-9d5e-2c4f1b8a7d10",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String id,

        @Schema(description = "Program title", example = "Hello World",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String title,

        @Schema(description = "Short description, empty when omitted",
                example = "My first program",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String description,

        @Schema(description = "Program source code",
                example = "public class Main {}",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String sourceCode,

        @Schema(description = "Language identifier", example = "java",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String language,

        @Schema(description = "Owner account identifier", example = "4f1c2c7e-2c1a-4e8e-9a4e-1b2c3d4e5f60",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String owner,

        @Schema(description = "Creation timestamp (ISO-8601)", example = "2026-12-16T10:15:30Z",
                requiredMode = Schema.RequiredMode.REQUIRED)
        Instant createdAt,

        @Schema(description = "Last update timestamp (ISO-8601)", example = "2026-12-16T10:20:00Z",
                requiredMode = Schema.RequiredMode.REQUIRED)
        Instant updatedAt) {

    public static ProgramResponse from(Program program) {
        return new ProgramResponse(
                program.id().toString(),
                program.title(),
                program.description(),
                program.sourceCode(),
                program.language().id(),
                program.owner().toString(),
                program.createdAt(),
                program.updatedAt());
    }
}
