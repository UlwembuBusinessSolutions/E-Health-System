package co.ehealth.platform.pharmacy;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// The pharmacy staff that stock workflows email. "Of a clinic" means its home
// facility or an additional facility they're assigned to. Nurses and doctors
// also have Pharmacy manage rights (to dispense), so the permission alone
// would email the whole clinic: these narrow it to pharmacists.
@Repository
public class PharmacyPeople {

    private static final String ACTIVE_PHARMACY_MANAGERS_OF_CLINIC = " FROM users u"
            + " JOIN user_roles ur ON ur.user_id = u.id"
            + " JOIN role_permissions rp ON rp.role_id = ur.role_id"
            + " JOIN permissions p ON p.id = rp.permission_id"
            + " WHERE u.status = 'ACTIVE' AND u.email IS NOT NULL AND p.code = 'PHRM:MANAGE'"
            + " AND (u.facility_id = :f OR EXISTS (SELECT 1 FROM user_facilities uf"
            + "      WHERE uf.user_id = u.id AND uf.facility_id = :f))";
    private static final String CURRENT_SAPC = "u.sapc_number IS NOT NULL AND u.sapc_expiry_date >= :today";

    private final EntityManager entityManager;

    public PharmacyPeople(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public record Recipient(UUID userId, String firstName, String lastName, String email) {

        public String fullName() {
            return firstName + " " + lastName;
        }
    }

    /** The clinic's pharmacists: the Pharmacist role or a current SAPC registration. */
    @Transactional(readOnly = true)
    public List<Recipient> pharmacists(UUID facilityId, LocalDate today) {
        return recipients("SELECT DISTINCT u.id, u.first_name, u.last_name, u.email" + ACTIVE_PHARMACY_MANAGERS_OF_CLINIC
                + " AND ((" + CURRENT_SAPC + ") OR EXISTS (SELECT 1 FROM user_roles ur2 JOIN roles r ON r.id = ur2.role_id"
                + "        WHERE ur2.user_id = u.id AND r.name = 'Pharmacist'))", facilityId, today);
    }

    /** Only pharmacists with a current SAPC registration: those who may approve. */
    @Transactional(readOnly = true)
    public List<Recipient> registeredPharmacists(UUID facilityId, LocalDate today) {
        return recipients("SELECT DISTINCT u.id, u.first_name, u.last_name, u.email" + ACTIVE_PHARMACY_MANAGERS_OF_CLINIC
                + " AND " + CURRENT_SAPC, facilityId, today);
    }

    @Transactional(readOnly = true)
    public Optional<Recipient> person(UUID userId) {
        if (userId == null) {
            return Optional.empty();
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT u.id, u.first_name, u.last_name, u.email"
                        + " FROM users u WHERE u.id = :id AND u.status = 'ACTIVE' AND u.email IS NOT NULL")
                .setParameter("id", userId).getResultList();
        return rows.stream().findFirst().map(PharmacyPeople::recipient);
    }

    private List<Recipient> recipients(String sql, UUID facilityId, LocalDate today) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery(sql + " ORDER BY u.first_name, u.last_name")
                .setParameter("f", facilityId).setParameter("today", today).getResultList();
        return rows.stream().map(PharmacyPeople::recipient).toList();
    }

    private static Recipient recipient(Object[] row) {
        return new Recipient((UUID) row[0], (String) row[1], (String) row[2], (String) row[3]);
    }
}
