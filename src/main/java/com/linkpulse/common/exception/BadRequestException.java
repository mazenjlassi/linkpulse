package com.linkpulse.common.exception;

/** Semantically invalid request that bean validation cannot express (400). */
public class BadRequestException extends RuntimeException {
    public BadRequestException(String message) {
        super(message);
    }
}
