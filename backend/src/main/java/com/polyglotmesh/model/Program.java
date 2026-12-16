package com.polyglotmesh.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One saved program owned by a registered account.
 *
 * <p>Source code is stored as ordinary text; saving it grants it no trust and
 * it never bypasses the execution endpoint's validation, admission control or
 * sandbox. Ownership is always the immutable account id resolved from the
 * authenticated JWT, never a value supplied by the client.</p>
 *
 * @param id         stable program identifier
 * @param title      human-readable name, non-blank and at most 120 characters
 * @param description optional short description, empty string when omitted
 * @param sourceCode program source text, at most 100,000 characters
 * @param language   recognised language identifier
 * @param owner      authenticated account id that owns the program
 * @param createdAt  creation timestamp
 * @param updatedAt  last modification timestamp
 */
public record Program(
        UUID id,
        String title,
        String description,
        String sourceCode,
        Language language,
        UUID owner,
        Instant createdAt,
        Instant updatedAt) {

    public Program {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(sourceCode, "sourceCode");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }
}
