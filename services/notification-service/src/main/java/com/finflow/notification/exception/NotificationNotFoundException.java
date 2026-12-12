package com.finflow.notification.exception;

import java.util.UUID;

/** No notification exists with the requested id. */
public class NotificationNotFoundException extends RuntimeException {

    public NotificationNotFoundException(UUID id) {
        super("No notification with id %s".formatted(id));
    }
}
