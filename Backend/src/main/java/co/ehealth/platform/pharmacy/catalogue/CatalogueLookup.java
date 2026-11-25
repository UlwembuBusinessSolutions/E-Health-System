package co.ehealth.platform.pharmacy.catalogue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// One choice in one catalogue dropdown. A choice is switched off rather than
// deleted, so products that already use it keep showing it. attributes holds
// the list's extra columns (CatalogueList.attributeFields()), by key.
@Entity
@Table(name = "pharmacy_catalogue_lookups")
public class CatalogueLookup {

    @Id
    @GeneratedValue
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "list_code", nullable = false, length = 40)
    private CatalogueList list;

    @Column(length = 60)
    private String code;

    @Column(nullable = false, length = 200)
    private String label;

    @Column(length = 300)
    private String description;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(nullable = false)
    private boolean active;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, String> attributes = new HashMap<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CatalogueLookup() {
    }

    public CatalogueLookup(CatalogueList list, String code, String label, String description,
                           Map<String, String> attributes, Instant now) {
        this.list = list;
        this.code = code;
        this.label = label;
        this.description = description;
        this.attributes = new HashMap<>(attributes);
        this.active = true;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String code, String label, String description, Map<String, String> attributes, boolean active,
                       Instant now) {
        this.code = code;
        this.label = label;
        this.description = description;
        this.attributes = new HashMap<>(attributes);
        this.active = active;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public CatalogueList getList() {
        return list;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public String getDescription() {
        return description;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isActive() {
        return active;
    }

    public Map<String, String> getAttributes() {
        // Map.copyOf would refuse an empty value stored by hand in the JSON.
        return attributes == null ? Map.of() : java.util.Collections.unmodifiableMap(new HashMap<>(attributes));
    }
}
