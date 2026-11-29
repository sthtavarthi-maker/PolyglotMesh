package com.polyglotmesh.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One language and whether this backend can execute it right now.
 *
 * @param id          API identifier, e.g. {@code javascript}
 * @param displayName human-readable name, e.g. {@code JavaScript}
 * @param available   true only when a real executor and its runtime/toolchain exist
 */
@Schema(description = "One product language and whether this deployment can execute it")
public record LanguageStatus(
        @Schema(
                description = "API identifier",
                example = "javascript",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String id,

        @Schema(
                description = "Human-readable name",
                example = "JavaScript",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String displayName,

        @Schema(
                description = "true only when an executor and its runtime/toolchain are installed",
                example = "true",
                requiredMode = Schema.RequiredMode.REQUIRED)
        boolean available) {
}
