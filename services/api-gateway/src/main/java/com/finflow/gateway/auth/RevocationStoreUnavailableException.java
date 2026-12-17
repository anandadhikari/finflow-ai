package com.finflow.gateway.auth;

/** Redis could not record or confirm a revocation, so refresh and logout fail closed with a 503. */
public class RevocationStoreUnavailableException extends RuntimeException {

    public RevocationStoreUnavailableException(Throwable cause) {
        super("Revocation store is unavailable", cause);
    }
}
