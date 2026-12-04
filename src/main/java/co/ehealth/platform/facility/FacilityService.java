package co.ehealth.platform.facility;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.security.CurrentStaff;

import co.ehealth.platform.identity.DuplicateFieldException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

// Started minimal — full Facility CRUD was deferred to Backend 1 per the
// Phase 1 dev brief's ownership split, and this slice originally only
// needed create() so a freshly provisioned tenant wasn't stuck unable to
// onboard staff (staff creation requires a facilityId). SADM-US-006 (Add a
// clinic to a tenant) is the first real facility-management story to land
// here; suspend/remove (SADM-US-007/008) still aren't built.
@Service
public class FacilityService {

    private final FacilityRepository facilityRepository;

    private final AuditLogService auditLogService;

    public FacilityService(FacilityRepository facilityRepository, AuditLogService auditLogService) {
        this.facilityRepository = facilityRepository;
        this.auditLogService = auditLogService;
    }

    // Pre-checked, not left to the table's own UNIQUE constraint, same
    // "friendly 409 over a bare constraint-violation 500" reasoning as
    // patient idNumber and organization slug — DataIntegrityViolationException
    // is still there as the race-condition backstop (GlobalExceptionHandler's
    // own why-note on that handler), not the primary path.
    public Facility create(String name, String code, FacilityType type, String address, String phone,
                            String operatingHours) {
        return create(name, code, type, address, phone, operatingHours, null);
    }

    public Facility create(String name, String code, FacilityType type, String address, String phone,
                            String operatingHours, UUID dispensingFacilityId) {
        return create(name, code, type, address, phone, operatingHours, dispensingFacilityId, null, null, null);
    }

    public Facility create(String name, String code, FacilityType type, String address, String phone,
                            String operatingHours, UUID dispensingFacilityId, Double geofenceLatitude,
                            Double geofenceLongitude, Integer geofenceRadiusMeters) {
        return create(name, code, type, address, phone, operatingHours, dispensingFacilityId,
                geofenceLatitude, geofenceLongitude, geofenceRadiusMeters, null);
    }

    public Facility create(String name, String code, FacilityType type, String address, String phone,
                            String operatingHours, UUID dispensingFacilityId, Double geofenceLatitude,
                            Double geofenceLongitude, Integer geofenceRadiusMeters, String geozoneCode) {
        if (facilityRepository.existsByCode(code)) {
            throw new DuplicateFieldException("code", "A clinic with this code already exists.");
        }
        Facility facility = new Facility(name, code, type);
        facility.setAddress(address);
        facility.setPhone(phone);
        facility.setOperatingHours(operatingHours);
        facility.setGeofence(geofenceLatitude, geofenceLongitude, geofenceRadiusMeters);
        facility.setGeozoneCode(geozoneCode);
        Facility saved = facilityRepository.save(facility);
        if (dispensingFacilityId != null) {
            setDispensingFacility(saved, dispensingFacilityId);
            saved = facilityRepository.save(saved);
        }
        return saved;
    }

    // visit.VisitService's own read — the module-boundary rule ("no module
    // calls another module's repository directly, only its service") means
    // a visit can't validate its own facilityId by querying
    // FacilityRepository itself.
    public Facility get(UUID id) {
        return facilityRepository.findById(id).orElseThrow(FacilityNotFoundException::new);
    }

    @Transactional
    public Facility update(UUID id, String name, String code, FacilityType type, String address, String phone,
                           String operatingHours, UUID dispensingFacilityId) {
        return updateDetails(id, name, code, type, address, phone, operatingHours, dispensingFacilityId,
                null, null, null, false, null, false);
    }

    @Transactional
    public Facility update(UUID id, String name, String code, FacilityType type, String address, String phone,
                           String operatingHours, UUID dispensingFacilityId, Double geofenceLatitude,
                           Double geofenceLongitude, Integer geofenceRadiusMeters) {
        return updateDetails(id, name, code, type, address, phone, operatingHours, dispensingFacilityId,
                geofenceLatitude, geofenceLongitude, geofenceRadiusMeters, true, null, false);
    }

    @Transactional
    public Facility update(UUID id, String name, String code, FacilityType type, String address, String phone,
                           String operatingHours, UUID dispensingFacilityId, Double geofenceLatitude,
                           Double geofenceLongitude, Integer geofenceRadiusMeters, String geozoneCode) {
        return updateDetails(id, name, code, type, address, phone, operatingHours, dispensingFacilityId,
                geofenceLatitude, geofenceLongitude, geofenceRadiusMeters, true, geozoneCode, true);
    }

    private Facility updateDetails(UUID id, String name, String code, FacilityType type, String address,
                                   String phone, String operatingHours, UUID dispensingFacilityId,
                                   Double geofenceLatitude, Double geofenceLongitude,
                                   Integer geofenceRadiusMeters, boolean updateGeofence, String geozoneCode,
                                   boolean updateGeozone) {
        Facility facility = get(id);
        if (facilityRepository.existsByCodeAndIdNot(code, id)) {
            throw new DuplicateFieldException("code", "A facility with this code already exists.");
        }
        String before = details(facility);
        facility.updateDetails(name, code, type);
        facility.setAddress(address);
        facility.setPhone(phone);
        facility.setOperatingHours(operatingHours);
        if (updateGeofence) facility.setGeofence(geofenceLatitude, geofenceLongitude, geofenceRadiusMeters);
        if (updateGeozone) facility.setGeozoneCode(geozoneCode);
        setDispensingFacility(facility, dispensingFacilityId);
        Facility saved = facilityRepository.save(facility);
        auditLogService.append(CurrentStaff.userId(), id, "FACILITY_UPDATED", "Facility", id.toString(), before,
                details(saved));
        return saved;
    }

    // SADM-US-006's read half, for the platform console's clinic list —
    // includes inactive facilities deliberately (unlike GET
    // /api/v1/facilities, which is the tenant-side staff-creation dropdown
    // and has no reason to offer a clinic nobody can be assigned to
    // anymore). A platform operator managing a tenant's facility network
    // needs to see the whole thing, not just what's currently assignable.
    public List<Facility> list() {
        return facilityRepository.findAll();
    }

    @Transactional
    public Facility setActive(UUID id, boolean active) {
        Facility facility = get(id);
        boolean before = facility.isActive();
        if (before == active) return facility;
        facility.setActive(active);
        Facility saved = facilityRepository.save(facility);
        auditLogService.append(CurrentStaff.userId(), id, "FACILITY_STATUS_UPDATED", "Facility", id.toString(),
                AuditDetails.of("active", before), AuditDetails.of("active", active));
        return saved;
    }

    /**
     * Where the patients of this facility are dispensed: the facility itself
     * (its own pharmacy or medicine room) unless it is set to send them to
     * another facility. "Send to pharmacy", pharmacy tickets and the
     * prescriber's stock check all go by this.
     */
    public Facility dispensingFacilityFor(UUID facilityId) {
        Facility facility = get(facilityId);
        if (facility.getDispensingFacilityId() == null) {
            return facility;
        }
        Facility dispensing = get(facility.getDispensingFacilityId());
        if (!dispensing.isActive()) {
            throw new DispensingFacilityUnavailableException(facility.getName() + "'s patients are dispensed at "
                    + dispensing.getName() + ", which is closed. An administrator can change this under Settings > Clinics.");
        }
        return dispensing;
    }

    // Null means "here". Another facility must exist, be open, and dispense
    // for itself (no chains: a pharmacy that sends its patients elsewhere is
    // not a pharmacy to send patients to).
    private void setDispensingFacility(Facility facility, UUID dispensingFacilityId) {
        if (dispensingFacilityId == null || dispensingFacilityId.equals(facility.getId())) {
            facility.dispenseAt(null);
            return;
        }
        Facility dispensing = get(dispensingFacilityId);
        if (!dispensing.isActive()) {
            throw new DispensingFacilityUnavailableException(dispensing.getName()
                    + " is closed, so it can't dispense for another clinic.");
        }
        if (dispensing.getDispensingFacilityId() != null) {
            throw new DispensingFacilityUnavailableException(dispensing.getName()
                    + " sends its own patients elsewhere, so it can't dispense for another clinic.");
        }
        facility.dispenseAt(dispensing.getId());
    }

    private static String details(Facility f) {
        return AuditDetails.of("name", f.getName(), "code", f.getCode(), "type", String.valueOf(f.getType()),
                "address", f.getAddress(), "phone", f.getPhone(), "operatingHours", f.getOperatingHours(),
                "dispensingFacilityId", String.valueOf(f.getDispensingFacilityId()),
                "geofenceLatitude", String.valueOf(f.getGeofenceLatitude()),
                "geofenceLongitude", String.valueOf(f.getGeofenceLongitude()),
                "geofenceRadiusMeters", String.valueOf(f.getGeofenceRadiusMeters()),
                "geozoneCode", f.getGeozoneCode());
    }
}
