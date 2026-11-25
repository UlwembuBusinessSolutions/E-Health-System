package co.ehealth.platform.pharmacy.purchasing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// One entry in an order's history timeline.
@Entity
@Table(name = "pharmacy_purchase_order_events")
public class PurchaseOrderEvent {

    public enum Kind {
        CREATED, EDITED, SUBMITTED, APPROVED, DECLINED, POSTED, CANCELLED, EMAILED, RECEIVED, RECEIPT_REVERSED,
        CLOSED_SHORT
    }

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "purchase_order_id", nullable = false, updatable = false)
    private UUID purchaseOrderId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private Kind kind;

    @Column(name = "actor_name", length = 200, updatable = false)
    private String actorName;

    @Column(length = 1000, updatable = false)
    private String detail;

    protected PurchaseOrderEvent() {
    }

    PurchaseOrderEvent(UUID purchaseOrderId, Instant occurredAt, Kind kind, String actorName, String detail) {
        this.purchaseOrderId = purchaseOrderId;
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
