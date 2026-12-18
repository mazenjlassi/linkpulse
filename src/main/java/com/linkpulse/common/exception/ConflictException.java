package com.linkpulse.common.exception;

/** Request conflicts with existing state, e.g. a duplicate custom alias or email (409). */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
