package com.finflow.notification.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One notification created from one consumed event. {@code event_id} is unique, so a redelivered event cannot
 * create a second notification even if the processed-event marker were lost.
 */
@Entity
@Table(name = "notifications")
public class NotificationEntity {

    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, unique = true)
    private UUID eventId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "exception_id")
    private UUID exceptionId;

    @Column(name = "transaction_reference", length = 50)
    private String transactionReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 20)
    private NotificationChannel channel;

    @Column(name = "recipient", nullable = false, length = 200)
    private String recipient;

    @Column(name = "subject", nullable = false, length = 255)
    private String subject;

    @Column(name = "body", nullable = false, length = 2000)
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private NotificationStatus status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    /** Guards the consumer and the retry job delivering the same notification concurrently. */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Required by JPA. */
    protected NotificationEntity() {
    }

    public NotificationEntity(UUID id,
                              UUID eventId,
                              String eventType,
                              UUID exceptionId,
                              String transactionReference,
                              NotificationChannel channel,
                              String recipient,
                              String subject,
                              String body,
                              Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.eventId = Objects.requireNonNull(eventId, "eventId");
        this.eventType = Objects.requireNonNull(eventType, "eventType");
        this.exceptionId = exceptionId;
        this.transactionReference = transactionReference;
        this.channel = Objects.requireNonNull(channel, "channel");
        this.recipient = Objects.requireNonNull(recipient, "recipient");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.body = Objects.requireNonNull(body, "body");
        this.status = NotificationStatus.PENDING;
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public void markSent(Instant now) {
        this.status = NotificationStatus.SENT;
        this.sentAt = Objects.requireNonNull(now, "now");
        this.lastError = null;
    }

    /**
     * Records a failed delivery. The row stays {@code PENDING} while the attempt budget remains so the retry job
     * picks it up; the attempt that spends the budget makes it terminal {@code FAILED}.
     *
     * @return true when this attempt made the notification terminal
     */
    public boolean markFailed(String reason, int maxAttempts) {
        this.attempts++;
        this.lastError = reason == null
                ? null
                : reason.substring(0, Math.min(reason.length(), MAX_ERROR_LENGTH));
        if (attempts >= Math.max(1, maxAttempts)) {
            this.status = NotificationStatus.FAILED;
            return true;
        }
        this.status = NotificationStatus.PENDING;
        return false;
    }

    public UUID getId() {
        return id;
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getEventType() {
        return eventType;
    }

    public UUID getExceptionId() {
        return exceptionId;
    }

    public String getTransactionReference() {
        return transactionReference;
    }

    public NotificationChannel getChannel() {
        return channel;
    }

    public String getRecipient() {
        return recipient;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public long getVersion() {
        return version;
    }
}
