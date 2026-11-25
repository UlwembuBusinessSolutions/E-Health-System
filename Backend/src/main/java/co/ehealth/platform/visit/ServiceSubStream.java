package co.ehealth.platform.visit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// A sub-stream within a stream (Tshwane's "Stream Classification"), e.g.
// Chronic Care -> Hypertension. Kept in Settings with its stream (V70). A
// sub-stream never moves to another stream: a visit stores both, and the
// database checks the pair.
@Entity
@Table(name = "service_sub_streams")
public class ServiceSubStream {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "stream_code", nullable = false, length = 30, updatable = false)
    private String streamCode;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ServiceSubStream() {
    }

    public ServiceSubStream(String streamCode, String name, int sortOrder, Instant now) {
        this.streamCode = streamCode;
        this.name = name;
        this.sortOrder = sortOrder;
        this.active = true;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String name, int sortOrder, boolean active, Instant now) {
        this.name = name;
        this.sortOrder = sortOrder;
        this.active = active;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getStreamCode() {
        return streamCode;
    }

    public String getName() {
        return name;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isActive() {
        return active;
    }
}
