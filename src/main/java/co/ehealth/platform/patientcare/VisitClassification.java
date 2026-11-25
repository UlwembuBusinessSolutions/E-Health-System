package co.ehealth.platform.patientcare;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// One stream and reason a visit is classified under (V76). The reason is one
// of the stream's sub-streams (Settings -> Streams); null for a stream that
// has none. Never edited: a classification is added or removed.
@Entity
@Table(name = "visit_classifications")
public class VisitClassification {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "visit_id", nullable = false, updatable = false)
    private UUID visitId;

    @Column(name = "stream_code", nullable = false, updatable = false, length = 30)
    private String streamCode;

    @Column(name = "sub_stream_id", updatable = false)
    private UUID subStreamId;

    @Column(name = "added_by_user_id", nullable = false, updatable = false)
    private UUID addedByUserId;

    @Column(name = "added_at", nullable = false, updatable = false)
    private Instant addedAt;

    protected VisitClassification() {
    }

    public VisitClassification(UUID visitId, String streamCode, UUID subStreamId, UUID addedByUserId, Instant addedAt) {
        this.visitId = visitId;
        this.streamCode = streamCode;
        this.subStreamId = subStreamId;
        this.addedByUserId = addedByUserId;
        this.addedAt = addedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getVisitId() {
        return visitId;
    }

    public String getStreamCode() {
        return streamCode;
    }

    public UUID getSubStreamId() {
        return subStreamId;
    }

    public Instant getAddedAt() {
        return addedAt;
    }
}
