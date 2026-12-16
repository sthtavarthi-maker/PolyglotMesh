package com.polyglotmesh.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One registered account.
 *
 * <p>Only the BCrypt hash of the password is kept; the plaintext is never stored
 * or logged. Accounts live in memory for v1.0 (see
 * {@link com.polyglotmesh.service.UserStore}), so they are lost when the process
 * restarts.</p>
 *
 * @param id           stable identifier used in tokens
 * @param email        normalised (trimmed, lower-case) login address
 * @param passwordHash BCrypt hash, never the plaintext
 * @param createdAt    registration timestamp
 */
public record UserAccount(UUID id, String email, String passwordHash, Instant createdAt) {

    public UserAccount {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(passwordHash, "passwordHash");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
