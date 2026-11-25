package co.ehealth.platform.pharmacy.catalogue;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.catalogue.CatalogueList.AttributeField;
import co.ehealth.platform.pharmacy.stock.ChangedFields;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

// The catalogue's dropdown lists ("sub-lists"): read them all at once so
// every select on a screen shows the same choices, and add, rename or
// switch off a choice, with its list's extra columns.
@Service
public class CatalogueLookupService {

    private static final int MAX_LABEL = 200;
    private static final int MAX_CODE = 60;
    private static final int MAX_DESCRIPTION = 300;
    private static final int MAX_ATTRIBUTE = 100;

    private final CatalogueLookupRepository repository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public CatalogueLookupService(CatalogueLookupRepository repository, AuditLogService auditLogService,
                                  Clock clock) {
        this.repository = repository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CatalogueLookup> all() {
        return repository.findAll();
    }

    // Everything on file, for checking the ids a product refers to and for
    // turning them back into words.
    @Transactional(readOnly = true)
    public CatalogueLookups lookups() {
        return new CatalogueLookups(repository.findAll());
    }

    @Transactional
    public CatalogueLookup add(CatalogueList list, String code, String label, String description,
                               Map<String, String> attributes, UUID actorUserId) {
        String cleanLabel = requireLabel(label);
        if (repository.findByListAndLabel(list, cleanLabel).isPresent()) {
            throw new PharmacyValidationException("\"" + cleanLabel + "\" is already in " + list.title() + ".");
        }
        CatalogueLookup saved = repository.save(new CatalogueLookup(list, clean(code, MAX_CODE, "code"), cleanLabel,
                clean(description, MAX_DESCRIPTION, "description"), cleanAttributes(list, attributes),
                clock.instant()));
        auditLogService.append(actorUserId, null, "CATALOGUE_LIST_ITEM_ADDED", "CatalogueLookup",
                saved.getId().toString(), null, AuditDetails.of(snapshot(saved)));
        return saved;
    }

    @Transactional
    public CatalogueLookup update(UUID id, String code, String label, String description,
                                  Map<String, String> attributes, boolean active, UUID actorUserId) {
        CatalogueLookup lookup = repository.findById(id)
                .orElseThrow(() -> new PharmacyValidationException("That list item no longer exists."));
        String cleanLabel = requireLabel(label);
        repository.findByListAndLabel(lookup.getList(), cleanLabel)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> {
                    throw new PharmacyValidationException(
                            "\"" + cleanLabel + "\" is already in " + lookup.getList().title() + ".");
                });
        Object[] before = snapshot(lookup);
        // A change that leaves the extra columns out keeps them as they are.
        Map<String, String> newAttributes = attributes == null ? lookup.getAttributes()
                : cleanAttributes(lookup.getList(), attributes);
        lookup.update(clean(code, MAX_CODE, "code"), cleanLabel, clean(description, MAX_DESCRIPTION, "description"),
                newAttributes, active, clock.instant());
        CatalogueLookup saved = repository.save(lookup);
        Object[] after = snapshot(saved);
        if (!java.util.Arrays.equals(before, after)) {
            ChangedFields changes = ChangedFields.between(before, after, "list", "label");
            auditLogService.append(actorUserId, null, "CATALOGUE_LIST_ITEM_UPDATED", "CatalogueLookup",
                    id.toString(), changes.before(), changes.after());
        }
        return saved;
    }

    // Used by the master-list import: a value the sheet names that the list
    // does not have yet is added rather than rejected. The import writes its
    // own audit entries, so this writes none.
    @Transactional
    public CatalogueLookup findOrAdd(CatalogueList list, String label) {
        String cleanLabel = requireLabel(label);
        return repository.findByListAndLabel(list, cleanLabel)
                .orElseGet(() -> repository.save(new CatalogueLookup(list, null, cleanLabel, null, Map.of(),
                        clock.instant())));
    }

    // Only the list's own extra columns, each in its own form: numbers as
    // numbers, Yes/No, and a LIST value must be an item of the list it names.
    private Map<String, String> cleanAttributes(CatalogueList list, Map<String, String> attributes) {
        Map<String, String> clean = new TreeMap<>();
        if (attributes == null) {
            return clean;
        }
        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            AttributeField field = list.attributeFields().stream().filter(f -> f.key().equals(entry.getKey()))
                    .findFirst().orElseThrow(() -> new PharmacyValidationException(
                            list.title() + " has no field called \"" + entry.getKey() + "\"."));
            String value = clean(entry.getValue(), MAX_ATTRIBUTE, field.label());
            if (value == null) {
                continue;
            }
            switch (field.type()) {
                case NUMBER -> {
                    try {
                        new BigDecimal(value);
                    } catch (NumberFormatException ex) {
                        throw new PharmacyValidationException(field.label() + " must be a number.");
                    }
                }
                case YES_NO -> {
                    if (!value.equals("Yes") && !value.equals("No")) {
                        throw new PharmacyValidationException(field.label() + " must be Yes or No.");
                    }
                }
                case LIST -> {
                    boolean known;
                    try {
                        known = repository.findById(UUID.fromString(value))
                                .filter(item -> item.getList() == field.list()).isPresent();
                    } catch (IllegalArgumentException ex) {
                        known = false;
                    }
                    if (!known) {
                        throw new PharmacyValidationException("Choose " + field.label() + " from "
                                + field.list().title() + ".");
                    }
                }
                case TEXT -> {
                }
            }
            clean.put(field.key(), value);
        }
        return clean;
    }

    private Object[] snapshot(CatalogueLookup lookup) {
        return new Object[] {"list", lookup.getList().title(), "label", lookup.getLabel(), "code", lookup.getCode(),
                "description", lookup.getDescription(), "active", lookup.isActive(),
                "details", detailsText(lookup)};
    }

    // The list's extra columns in words for the audit trail, e.g.
    // "Bin category: Shelves; Bin number: 12" (a LIST value by its label).
    private String detailsText(CatalogueLookup lookup) {
        Map<String, String> values = lookup.getAttributes();
        List<String> parts = new java.util.ArrayList<>();
        for (AttributeField field : lookup.getList().attributeFields()) {
            String value = values.get(field.key());
            if (value == null) {
                continue;
            }
            if (field.type() == CatalogueList.AttributeType.LIST) {
                value = labelOf(value).orElse(value);
            }
            parts.add(field.label() + ": " + value);
        }
        return parts.isEmpty() ? null : String.join("; ", parts);
    }

    private java.util.Optional<String> labelOf(String id) {
        try {
            return repository.findById(UUID.fromString(id)).map(CatalogueLookup::getLabel);
        } catch (IllegalArgumentException ex) {
            return java.util.Optional.empty();
        }
    }

    private static String requireLabel(String label) {
        String cleaned = clean(label, MAX_LABEL, "name");
        if (cleaned == null) {
            throw new PharmacyValidationException("Enter a name for the list item.");
        }
        return cleaned;
    }

    private static String clean(String value, int max, String what) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim().replaceAll("\\s+", " ");
        if (trimmed.length() > max) {
            throw new PharmacyValidationException("The " + what + " can be at most " + max + " characters.");
        }
        return trimmed;
    }
}
