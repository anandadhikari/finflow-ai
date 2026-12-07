package com.finflow.gateway.auth;

/** Maps to HTTP 401. The message never says whether the user exists. */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid username or password");
    }
}
