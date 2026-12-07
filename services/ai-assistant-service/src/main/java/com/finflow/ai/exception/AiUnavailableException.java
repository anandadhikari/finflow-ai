package com.finflow.ai.exception;

/** Maps to HTTP 503: a model or the knowledge base could not be reached for an action that cannot degrade. */
public class AiUnavailableException extends RuntimeException {

    public AiUnavailableException(String message) {
        super(message);
    }

    public AiUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
