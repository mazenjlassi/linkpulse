package com.linkpulse.common.exception;

/** The short code exists but must not be redirected (410 Gone). */
public class LinkGoneException extends RuntimeException {

    public enum Reason {
        INACTIVE("Short link is disabled"),
        EXPIRED("Short link has expired");

        private final String message;

        Reason(String message) {
            this.message = message;
        }

        public String message() {
            return message;
        }
    }

    private final Reason reason;

    public LinkGoneException(Reason reason) {
        super(reason.message());
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
