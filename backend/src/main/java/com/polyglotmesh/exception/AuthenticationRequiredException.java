package com.polyglotmesh.exception;

/** Raised when a protected action has no authenticated caller. Maps to 401. */
public class AuthenticationRequiredException extends RuntimeException {

    public AuthenticationRequiredException() {
        super("Authentication required.");
    }
}
