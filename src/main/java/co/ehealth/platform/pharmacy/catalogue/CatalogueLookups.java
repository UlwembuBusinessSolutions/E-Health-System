package co.ehealth.platform.pharmacy.catalogue;

import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// A snapshot of every dropdown choice, loaded once per request, for checking
// that an id a product refers to really belongs to the list its field uses
// and for turning ids back into words (descriptions, audit entries).
public final class CatalogueLookups {

    private final Map<UUID, CatalogueLookup> byId;

    CatalogueLookups(Collection<CatalogueLookup> all) {
        this.byId = all.stream().collect(Collectors.toMap(CatalogueLookup::getId, Function.identity()));
    }

    // Null stays null (the field is optional); an id from another list or
    // one that does not exist is the caller's mistake.
    public void require(CatalogueList list, UUID id) {
        if (id == null) {
            return;
        }
        CatalogueLookup lookup = byId.get(id);
        if (lookup == null || lookup.getList() != list) {
            throw new PharmacyValidationException(
                    "Choose a value from " + list.title() + ". The one sent is not in that list.");
        }
    }

    public void requireAll(CatalogueList list, Set<UUID> ids) {
        if (ids != null) {
            ids.forEach(id -> require(list, id));
        }
    }

    // A value of one of the item's extra columns (CatalogueList.attributeFields()).
    public String attribute(UUID id, String key) {
        CatalogueLookup lookup = id == null ? null : byId.get(id);
        return lookup == null ? null : lookup.getAttributes().get(key);
    }

    public String label(UUID id) {
        CatalogueLookup lookup = id == null ? null : byId.get(id);
        return lookup == null ? null : lookup.getLabel();
    }

    // Labels of a pick-many field, in a stable order.
    public String labels(Set<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return null;
        }
        return ids.stream().map(this::label).filter(java.util.Objects::nonNull).sorted()
                .collect(Collectors.joining(", "));
    }
}
