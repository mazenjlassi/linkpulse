package com.linkpulse.common.exception;

/** Credentials were valid but the account has been disabled by an administrator (403). */
public class AccountDisabledException extends RuntimeException {
    public AccountDisabledException() {
        super("Account is disabled");
    }
}
