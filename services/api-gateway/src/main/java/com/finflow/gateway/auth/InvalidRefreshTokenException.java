package com.finflow.gateway.auth;

/** A refresh token is unknown, expired, rotated already or revoked. All of these get the same 401. */
public class InvalidRefreshTokenException extends RuntimeException {

    public InvalidRefreshTokenException() {
        super("Invalid or expired refresh token");
    }
}
