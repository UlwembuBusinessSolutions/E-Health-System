package co.ehealth.platform.pharmacy.requisition;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// One entry in a requisition's history panel.
@Entity
@Table(name = "pharmacy_requisition_events")
public class RequisitionEvent {

    public enum Kind {
        CREATED, SUBMITTED, APPROVED, DECLINED, ISSUED, CLOSED, CANCELLED, EMAILED
    }

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "requisition_id", nullable = false, updatable = false)
    private UUID requisitionId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30, updatable = false)
    private Kind kind;

    @Column(name = "actor_name", length = 200, updatable = false)
    private String actorName;

    @Column(length = 500, updatable = false)
    private String detail;

    protected RequisitionEvent() {
    }

    public RequisitionEvent(UUID requisitionId, Instant occurredAt, Kind kind, String actorName, String detail) {
        this.requisitionId = requisitionId;
        this.occurredAt = occurredAt;
        this.kind = kind;
        this.actorName = actorName;
        this.detail = detail;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Kind getKind() {
        return kind;
    }

    public String getActorName() {
        return actorName;
    }

    public String getDetail() {
        return detail;
    }
}
