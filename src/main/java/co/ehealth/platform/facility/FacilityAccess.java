package co.ehealth.platform.facility;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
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
                        + " OR EXISTS (SELECT 1 FROM user_facilities uf WHERE uf.user_id = :u AND uf.facility_id = f.id)"
                        + " OR EXISTS (SELECT 1 FROM facility_access_overrides fao WHERE fao.user_id = :u"
                        + " AND fao.facility_id = f.id AND fao.revoked_at IS NULL AND fao.expires_at > now())"
                        + " OR EXISTS (SELECT 1 FROM user_geozones ug WHERE ug.user_id = :u"
                        + " AND ug.geozone_code = f.geozone_code AND f.geozone_code IS NOT NULL))")
                .setParameter("u", userId).getResultList();
        return ids.stream().collect(Collectors.toUnmodifiableSet());
    }

    /** Refuses (403) a facility the person isn't assigned to. */
    public void require(UUID userId, UUID facilityId) {
        if (facilityId == null || !facilityIds(userId).contains(facilityId)) {
            throw new FacilityAccessDeniedException();
        }
    }

    /** True only for an explicit primary or additional user assignment. */
    @Transactional(readOnly = true)
    public boolean isAssigned(UUID userId, UUID facilityId) {
        if (userId == null || facilityId == null) return false;
        Number count = (Number) entityManager.createNativeQuery(
                        "SELECT CASE WHEN EXISTS (SELECT 1 FROM user_facilities"
                                + " WHERE user_id = :u AND facility_id = :f)"
                                + " OR EXISTS (SELECT 1 FROM users"
                                + " WHERE id = :u AND facility_id = :f)"
                                + " OR EXISTS (SELECT 1 FROM facilities f JOIN user_geozones ug"
                                + " ON ug.geozone_code = f.geozone_code WHERE ug.user_id = :u AND f.id = :f)"
                                + " THEN 1 ELSE 0 END")
                .setParameter("u", userId).setParameter("f", facilityId).getSingleResult();
        return count.longValue() > 0;
    }

    public Optional<ActiveOverride> activeOverride(UUID userId, UUID facilityId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery(
                        "SELECT id, reason, expires_at FROM facility_access_overrides"
                                + " WHERE user_id = :u AND facility_id = :f AND revoked_at IS NULL"
                                + " AND expires_at > now() ORDER BY expires_at DESC LIMIT 1")
                .setParameter("u", userId).setParameter("f", facilityId).getResultList();
        if (rows.isEmpty()) return Optional.empty();
        Object[] row = rows.getFirst();
        Instant expiresAt = row[2] instanceof Instant instant ? instant
                : row[2] instanceof OffsetDateTime offsetDateTime ? offsetDateTime.toInstant()
                : ((java.sql.Timestamp) row[2]).toInstant();
        return Optional.of(new ActiveOverride((UUID) row[0], (String) row[1], expiresAt));
    }

    public boolean hasConfiguredGeozone(UUID facilityId) {
        Number count = (Number) entityManager.createNativeQuery(
                        "SELECT CASE WHEN geofence_latitude IS NOT NULL AND geofence_longitude IS NOT NULL"
                                + " AND geofence_radius_meters IS NOT NULL THEN 1 ELSE 0 END"
                                + " FROM facilities WHERE id = :facilityId")
                .setParameter("facilityId", facilityId).getSingleResult();
        return count.intValue() == 1;
    }

    /** ORG_ADMIN is the only tenant role allowed to use the audited override. */
    @Transactional(readOnly = true)
    public boolean isOrganizationAdmin(UUID userId) {
        Number count = (Number) entityManager.createNativeQuery(
                        "SELECT count(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id"
                                + " WHERE ur.user_id = :u AND r.name = 'ORG_ADMIN'")
                .setParameter("u", userId).getSingleResult();
        return count.longValue() > 0;
    }

    /** Location is supplied per request and is never written to the database. */
    @Transactional(readOnly = true)
    public boolean isWithinGeozone(UUID facilityId, Double latitude, Double longitude, Double accuracyMeters) {
        if (latitude == null || longitude == null || accuracyMeters == null
                || !Double.isFinite(latitude) || !Double.isFinite(longitude) || !Double.isFinite(accuracyMeters)
                || latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180 || accuracyMeters < 0) {
            return false;
        }
        Object[] zone = (Object[]) entityManager.createNativeQuery(
                        "SELECT geofence_latitude, geofence_longitude, geofence_radius_meters"
                                + " FROM facilities WHERE id = :facilityId")
                .setParameter("facilityId", facilityId).getSingleResult();
        if (zone[0] == null || zone[1] == null || zone[2] == null) return false;

        double zoneLatitude = ((Number) zone[0]).doubleValue();
        double zoneLongitude = ((Number) zone[1]).doubleValue();
        double radiusMeters = ((Number) zone[2]).doubleValue();
        double distanceMeters = distanceMeters(latitude, longitude, zoneLatitude, zoneLongitude);
        // Requiring the accuracy circle to fit within the zone avoids accepting
        // a device whose reported point is inside while its uncertainty extends outside.
        return distanceMeters + accuracyMeters <= radiusMeters;
    }

    private static double distanceMeters(double latitudeA, double longitudeA, double latitudeB, double longitudeB) {
        double earthRadiusMeters = 6_371_000;
        double deltaLatitude = Math.toRadians(latitudeB - latitudeA);
        double deltaLongitude = Math.toRadians(longitudeB - longitudeA);
        double a = Math.sin(deltaLatitude / 2) * Math.sin(deltaLatitude / 2)
                + Math.cos(Math.toRadians(latitudeA)) * Math.cos(Math.toRadians(latitudeB))
                * Math.sin(deltaLongitude / 2) * Math.sin(deltaLongitude / 2);
        return earthRadiusMeters * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public record ActiveOverride(UUID id, String reason, Instant expiresAt) { }

    /** Visit-ID endpoints are facility scoped even when their response omits facilityId. */
    @Transactional(readOnly = true)
    public UUID requireVisit(UUID userId, UUID visitId) {
        if (visitId == null) throw new FacilityAccessDeniedException();
        @SuppressWarnings("unchecked")
        List<UUID> facilityIds = entityManager.createNativeQuery("SELECT facility_id FROM visits WHERE id = :visitId")
                .setParameter("visitId", visitId).getResultList();
        if (facilityIds.isEmpty()) throw new FacilityAccessDeniedException();
        UUID facilityId = facilityIds.getFirst();
        require(userId, facilityId);
        return facilityId;
    }
}
