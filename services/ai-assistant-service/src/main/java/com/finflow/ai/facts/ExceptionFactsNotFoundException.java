package com.finflow.ai.facts;

import java.util.UUID;

/** Maps to HTTP 404: the exception does not exist upstream. */
public class ExceptionFactsNotFoundException extends RuntimeException {

    public ExceptionFactsNotFoundException(UUID exceptionId) {
        super("Reconciliation exception %s was not found".formatted(exceptionId));
    }
}
