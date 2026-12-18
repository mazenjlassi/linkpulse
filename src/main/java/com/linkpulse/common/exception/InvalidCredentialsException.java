package com.linkpulse.common.exception;

/** Email/password combination is wrong (401). */
public class InvalidCredentialsException extends RuntimeException {
    public InvalidCredentialsException() {
        super("Invalid email or password");
    }
}
