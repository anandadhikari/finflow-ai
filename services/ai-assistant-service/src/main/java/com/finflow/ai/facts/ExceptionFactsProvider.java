package com.finflow.ai.facts;

import java.util.UUID;

/** Port for loading verified facts. The HTTP adapter is the production implementation. */
public interface ExceptionFactsProvider {

    /** @throws ExceptionFactsNotFoundException when no such exception exists */
    ExceptionFacts fetch(UUID exceptionId);
}
