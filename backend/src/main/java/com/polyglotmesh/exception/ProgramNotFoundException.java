package com.polyglotmesh.exception;

/**
 * Raised when a program does not exist or is not owned by the current account.
 *
 * <p>Both cases produce the same safe {@code 404} response so the API does not
 * reveal whether another user's private program exists.</p>
 */
public class ProgramNotFoundException extends RuntimeException {

    public ProgramNotFoundException() {
        super("Program not found.");
    }
}
