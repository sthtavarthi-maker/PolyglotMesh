package com.polyglotmesh.exception;

/** Raised when a registration address is already taken. Maps to 409. */
public class DuplicateAccountException extends RuntimeException {

    public DuplicateAccountException() {
        super("An account with this email already exists.");
    }
}
