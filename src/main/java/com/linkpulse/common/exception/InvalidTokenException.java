package com.linkpulse.common.exception;

/** Malformed, expired or otherwise unusable authentication token (401). */
public class InvalidTokenException extends RuntimeException {
    public InvalidTokenException(String message) {
        super(message);
    }
}
