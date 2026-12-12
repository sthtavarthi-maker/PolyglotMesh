package com.polyglotmesh.exception;

import com.polyglotmesh.model.Language;

/**
 * Raised when a known language has no execution engine registered yet.
 *
 * <p>Returned when a known language has no adapter, or when its runtime or
 * toolchain is missing on this host. This is a deliberate "not available"
 * answer, not simulated execution.</p>
 */
public class ExecutionUnavailableException extends RuntimeException {

    private final Language language;

    public ExecutionUnavailableException(Language language) {
        super("No execution engine is available for '" + language.id() + "' yet.");
        this.language = language;
    }

    public Language language() {
        return language;
    }
}
