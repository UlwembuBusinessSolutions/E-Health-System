package co.ehealth.platform.pharmacy.stock;

import co.ehealth.platform.core.audit.AuditDetails;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

// The before/after JSON for an edit's audit entry, keeping only the fields
// the edit actually changed, so an admin sees what moved rather than the
// whole record twice. Both snapshots are key/value pairs in the same order
// (the AuditDetails.of() shape); keys named in alwaysKept stay in even when
// unchanged, so the entry still says in words which record was edited.
public record ChangedFields(String before, String after) {

    public static ChangedFields between(Object[] before, Object[] after, String... alwaysKept) {
        if (before.length != after.length || before.length % 2 != 0) {
            throw new IllegalArgumentException("ChangedFields needs two key/value snapshots of the same fields");
        }
        List<String> kept = List.of(alwaysKept);
        List<Object> oldValues = new ArrayList<>();
        List<Object> newValues = new ArrayList<>();
        for (int i = 0; i < after.length; i += 2) {
            Object key = after[i];
            if (kept.contains(key) || !Objects.equals(before[i + 1], after[i + 1])) {
                oldValues.add(key);
                oldValues.add(before[i + 1]);
                newValues.add(key);
                newValues.add(after[i + 1]);
            }
        }
        return new ChangedFields(AuditDetails.of(oldValues.toArray()), AuditDetails.of(newValues.toArray()));
    }
}
