package com.finflow.ai.facts;

/** Maps to HTTP 502: the facts could not be loaded, so no investigation is attempted. */
public class ExceptionFactsUnavailableException extends RuntimeException {

    public ExceptionFactsUnavailableException(String message) {
        super(message);
    }
}
