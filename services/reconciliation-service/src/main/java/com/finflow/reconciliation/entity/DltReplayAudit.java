package com.finflow.reconciliation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One replayed dead-letter record: who replayed it, from where, and whether the republish succeeded. */
@Entity
@Table(name = "dlt_replay_audit")
public class DltReplayAudit {

    @Id
    private UUID id;

    @Column(name = "source_topic", nullable = false, length = 100)
    private String sourceTopic;

    @Column(name = "dlt_topic", nullable = false, length = 100)
    private String dltTopic;

    @Column(name = "record_key", length = 100)
    private String recordKey;

    @Column(name = "record_offset")
    private Long recordOffset;

    @Column(name = "partition")
    private Integer partition;

    @Column(name = "replayed_by", nullable = false, length = 100)
    private String replayedBy;

    @Column(name = "replayed_at", nullable = false)
    private Instant replayedAt;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    protected DltReplayAudit() {
        // For JPA.
    }

    public DltReplayAudit(UUID id,
                          String sourceTopic,
                          String dltTopic,
                          String recordKey,
                          Long recordOffset,
                          Integer partition,
                          String replayedBy,
                          Instant replayedAt,
                          String status,
                          String errorMessage) {
        this.id = Objects.requireNonNull(id, "id");
        this.sourceTopic = Objects.requireNonNull(sourceTopic, "sourceTopic");
        this.dltTopic = Objects.requireNonNull(dltTopic, "dltTopic");
        this.recordKey = recordKey;
        this.recordOffset = recordOffset;
        this.partition = partition;
        this.replayedBy = Objects.requireNonNull(replayedBy, "replayedBy");
        this.replayedAt = Objects.requireNonNull(replayedAt, "replayedAt");
        this.status = Objects.requireNonNull(status, "status");
        this.errorMessage = errorMessage;
    }

    public String getStatus() {
        return status;
    }

    public String getReplayedBy() {
        return replayedBy;
    }

    public String getSourceTopic() {
        return sourceTopic;
    }

    public Long getRecordOffset() {
        return recordOffset;
    }
}
