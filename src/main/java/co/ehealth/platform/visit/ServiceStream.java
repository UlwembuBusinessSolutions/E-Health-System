package co.ehealth.platform.visit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

// A queue stream (Acute Episodic Care, Chronic Care, ...), kept in Settings
// so an administrator can add one, rename it, change its ticket letter or
// colour, or switch it off (V70). Visits and tokens store the stream's code,
// which never changes once the stream exists, so renaming a stream renames it
// everywhere and nothing stored has to be rewritten.
//
// ticketLetter is printed on each ticket (A004). A token keeps the letter it
// was issued with (queue_tokens.token_prefix), so changing a stream's letter
// only affects tickets issued after the change.
@Entity
@Table(name = "service_streams")
public class ServiceStream {

    @Id
    @Column(name = "code", length = 30)
    private String code;

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    @Column(name = "description", length = 120)
    private String description;

    @Column(name = "ticket_letter", nullable = false, length = 1)
    private String ticketLetter;

    @Column(name = "colour", nullable = false, length = 7)
    private String colour;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ServiceStream() {
    }

    public ServiceStream(String code, String name, String description, String ticketLetter, String colour,
                         int sortOrder, Instant now) {
        this.code = code;
        this.name = name;
        this.description = description;
        this.ticketLetter = ticketLetter;
        this.colour = colour;
        this.sortOrder = sortOrder;
        this.active = true;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String name, String description, String ticketLetter, String colour, int sortOrder,
                       boolean active, Instant now) {
        this.name = name;
        this.description = description;
        this.ticketLetter = ticketLetter;
        this.colour = colour;
        this.sortOrder = sortOrder;
        this.active = active;
        this.updatedAt = now;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getTicketLetter() {
        return ticketLetter;
    }

    public String getColour() {
        return colour;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
