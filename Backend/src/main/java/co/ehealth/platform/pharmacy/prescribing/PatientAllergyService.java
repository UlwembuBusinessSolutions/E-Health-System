package co.ehealth.platform.pharmacy.prescribing;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.ClinicalRoles;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.patient.PatientService;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// A patient's allergies, from the allergy list (Medicines & allergies): what
// Generate Prescription checks every medicine against. Recorded by clinical
// and pharmacy staff; removing one keeps the row, so the record still shows
// what was known when. "No known allergies" is recorded too, so a prescriber
// knows the patient was asked; adding an allergy clears it.
@Service
public class PatientAllergyService {

    static final Set<String> RECORDING_ROLES;

    static {
        Set<String> roles = new HashSet<>(ClinicalRoles.NAMES);
        roles.add("Pharmacist");
        roles.add("Pharmacy Manager");
        RECORDING_ROLES = Set.copyOf(roles);
    }

    private final EntityManager em;
    private final PatientService patients;
    private final PermissionService permissions;
    private final AuditLogService audit;
    private final Clock clock;

    public PatientAllergyService(EntityManager em, PatientService patients, PermissionService permissions,
                                 AuditLogService audit, Clock clock) {
        this.em = em;
        this.patients = patients;
        this.permissions = permissions;
        this.audit = audit;
        this.clock = clock;
    }

    public enum Status { UNKNOWN, NONE_KNOWN, KNOWN }

    public record PatientAllergy(UUID id, UUID allergyId, String code, String name, String reaction,
                                 String recordedByName, Instant recordedAt) {
    }

    // reviewedByName/reviewedAt: who recorded "no known allergies" and when.
    public record AllergyRecord(Status status, List<PatientAllergy> allergies, String reviewedByName, Instant reviewedAt) {
    }

    private static Instant instant(Object o) {
        if (o == null) {
            return null;
        }
        return o instanceof Timestamp t ? t.toInstant() : o instanceof Instant i ? i : ((OffsetDateTime) o).toInstant();
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public AllergyRecord view(UUID patientId) {
        permissions.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        patients.get(patientId);
        return record(patientId);
    }

    @SuppressWarnings("unchecked")
    AllergyRecord record(UUID patientId) {
        List<PatientAllergy> allergies = ((List<Object[]>) em.createNativeQuery(
                        "SELECT pa.id, a.id, a.code, a.name, pa.reaction, u.first_name || ' ' || u.last_name, pa.recorded_at"
                                + " FROM patient_allergies pa JOIN allergies a ON a.id = pa.allergy_id"
                                + " LEFT JOIN users u ON u.id = pa.recorded_by"
                                + " WHERE pa.patient_id = :p AND pa.removed_at IS NULL ORDER BY a.code_key")
                .setParameter("p", patientId).getResultList())
                .stream().map(r -> new PatientAllergy((UUID) r[0], (UUID) r[1], (String) r[2], (String) r[3], (String) r[4],
                        (String) r[5], instant(r[6]))).toList();
        if (!allergies.isEmpty()) {
            return new AllergyRecord(Status.KNOWN, allergies, null, null);
        }
        List<Object[]> review = em.createNativeQuery("SELECT r.no_known, u.first_name || ' ' || u.last_name, r.confirmed_at"
                        + " FROM patient_allergy_reviews r LEFT JOIN users u ON u.id = r.confirmed_by WHERE r.patient_id = :p")
                .setParameter("p", patientId).getResultList();
        if (!review.isEmpty() && Boolean.TRUE.equals(review.get(0)[0])) {
            return new AllergyRecord(Status.NONE_KNOWN, List.of(), (String) review.get(0)[1], instant(review.get(0)[2]));
        }
        return new AllergyRecord(Status.UNKNOWN, List.of(), null, null);
    }

    private void requireRecorder() {
        permissions.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        permissions.requireAnyRole(RECORDING_ROLES, "Only clinical and pharmacy staff can record a patient's allergies.");
    }

    @Transactional
    public AllergyRecord add(UUID patientId, UUID allergyId, String reaction, UUID userId) {
        requireRecorder();
        patients.get(patientId);
        List<?> allergy = em.createNativeQuery("SELECT code FROM allergies WHERE id = :id AND active").setParameter("id", allergyId)
                .getResultList();
        if (allergy.isEmpty()) {
            throw new PharmacyValidationException("Choose an allergy from the list.");
        }
        String note = reaction == null || reaction.isBlank() ? null : reaction.trim();
        if (note != null && note.length() > 300) {
            throw new PharmacyValidationException("The reaction can be at most 300 characters.");
        }
        int added = em.createNativeQuery("INSERT INTO patient_allergies (patient_id, allergy_id, reaction, recorded_by, recorded_at)"
                        + " VALUES (:p, :a, :r, :u, :t) ON CONFLICT DO NOTHING")
                .setParameter("p", patientId).setParameter("a", allergyId).setParameter("r", note).setParameter("u", userId)
                .setParameter("t", Timestamp.from(clock.instant())).executeUpdate();
        em.createNativeQuery("DELETE FROM patient_allergy_reviews WHERE patient_id = :p").setParameter("p", patientId).executeUpdate();
        if (added > 0) {
            audit.append(userId, null, "PATIENT_ALLERGY_ADDED", "Patient", patientId.toString(), null,
                    AuditDetails.of("allergy", allergy.get(0)));
        }
        return record(patientId);
    }

    @Transactional
    public AllergyRecord remove(UUID patientId, UUID patientAllergyId, String reason, UUID userId) {
        requireRecorder();
        String why = reason == null ? "" : reason.trim();
        if (why.isEmpty()) {
            throw new PharmacyValidationException("Say why the allergy is being removed (recorded in error, for example).");
        }
        int removed = em.createNativeQuery("UPDATE patient_allergies SET removed_by = :u, removed_at = :t, removal_reason = :r"
                        + " WHERE id = :id AND patient_id = :p AND removed_at IS NULL")
                .setParameter("u", userId).setParameter("t", Timestamp.from(clock.instant()))
                .setParameter("r", why.length() > 300 ? why.substring(0, 300) : why)
                .setParameter("id", patientAllergyId).setParameter("p", patientId).executeUpdate();
        if (removed == 0) {
            throw new PharmacyValidationException("That allergy isn't on the patient's record.");
        }
        audit.append(userId, null, "PATIENT_ALLERGY_REMOVED", "Patient", patientId.toString(),
                AuditDetails.of("patientAllergy", patientAllergyId.toString()), AuditDetails.of("reason", why));
        return record(patientId);
    }

    // Asked: the patient knows of no allergies.
    @Transactional
    public AllergyRecord confirmNoneKnown(UUID patientId, UUID userId) {
        requireRecorder();
        patients.get(patientId);
        if (record(patientId).status() == Status.KNOWN) {
            throw new PharmacyValidationException("The patient has allergies recorded. Remove them first if they were recorded in error.");
        }
        em.createNativeQuery("INSERT INTO patient_allergy_reviews (patient_id, no_known, confirmed_by, confirmed_at)"
                        + " VALUES (:p, TRUE, :u, :t) ON CONFLICT (patient_id) DO UPDATE SET no_known = TRUE,"
                        + " confirmed_by = :u, confirmed_at = :t")
                .setParameter("p", patientId).setParameter("u", userId).setParameter("t", Timestamp.from(clock.instant()))
                .executeUpdate();
        audit.append(userId, null, "PATIENT_NO_KNOWN_ALLERGIES", "Patient", patientId.toString(), null, null);
        return record(patientId);
    }
}
