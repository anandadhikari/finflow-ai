package com.finflow.notification.entity;

/** Delivery state of one notification. {@code FAILED} is terminal once the attempt budget is spent. */
public enum NotificationStatus {
    PENDING,
    SENT,
    FAILED
}
