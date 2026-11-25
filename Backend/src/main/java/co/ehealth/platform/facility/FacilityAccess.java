package co.ehealth.platform.facility;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Which of the organisation's facilities a person may act for: their home
// facility and any additional ones they're assigned to. Organisation admins
// may act for every facility. Another organisation's facilities never appear:
// each organisation has its own schema. Closed facilities are included, so
// their records stay readable; anything that starts new work at a facility
// checks that it is open.
@Component
public class FacilityAccess {

    private static final String ORG_ADMIN = "ORG_ADMIN";

    private final EntityManager entityManager;

    public FacilityAccess(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public Set<UUID> facilityIds(UUID userId) {
        @SuppressWarnings("unchecked")
        List<UUID> ids = entityManager.createNativeQuery("SELECT f.id FROM facilities f WHERE ("
                        + " EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id"
                        + "         WHERE ur.user_id = :u AND r.name = '" + ORG_ADMIN + "')"
                        + " OR f.id = (SELECT u.facility_id FROM users u WHERE u.id = :u)"
                        + " OR EXISTS (SELECT 1 FROM user_facilities uf WHERE uf.user_id = :u AND uf.facility_id = f.id))")
                .setParameter("u", userId).getResultList();
        return ids.stream().collect(Collectors.toUnmodifiableSet());
    }

    /** Refuses (403) a facility the person isn't assigned to. */
    public void require(UUID userId, UUID facilityId) {
        if (facilityId == null || !facilityIds(userId).contains(facilityId)) {
            throw new FacilityAccessDeniedException();
        }
    }
}
