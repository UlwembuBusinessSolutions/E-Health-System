package com.company.fingerprint.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Who did what, where and when: the audit trail POPIA expects for biometric processing. */
@Entity
@Table(name = "fingerprint_audit")
public class AuditEvent {

    public enum Action { ENROLL, VERIFY, IDENTIFY, DELETE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 16)
    private String action;

    @Column(name = "user_id", length = 64)
    private String userId;

    @Column(nullable = false, length = 32)
    private String result;

    private Double score;

    @Column(name = "station_id", length = 64)
    private String stationId;

    @Column(name = "performed_by", length = 128)
    private String performedBy;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected AuditEvent() {}

    public AuditEvent(Action action, String userId, String result, Double score,
                      String stationId, String performedBy) {
        this.action = action.name();
        this.userId = userId;
        this.result = result;
        this.score = score;
        this.stationId = stationId;
        this.performedBy = performedBy;
        this.occurredAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getAction() { return action; }
    public String getUserId() { return userId; }
    public String getResult() { return result; }
    public Double getScore() { return score; }
    public String getStationId() { return stationId; }
    public String getPerformedBy() { return performedBy; }
    public Instant getOccurredAt() { return occurredAt; }
}
