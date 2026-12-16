package com.polyglotmesh.exception;

/**
 * Raised when an email/password pair does not match. Maps to 401.
 *
 * <p>The message is deliberately the same for an unknown address and a wrong
 * password so the response cannot be used to enumerate accounts.</p>
 */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid email or password.");
    }
}
