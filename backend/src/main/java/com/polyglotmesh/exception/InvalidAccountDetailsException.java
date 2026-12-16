package com.polyglotmesh.exception;

/**
 * Raised when account details are syntactically valid JSON but cannot be used,
 * for example a password longer than BCrypt's 72-byte input limit. Maps to 400.
 */
public class InvalidAccountDetailsException extends RuntimeException {

    public InvalidAccountDetailsException(String message) {
        super(message);
    }
}
