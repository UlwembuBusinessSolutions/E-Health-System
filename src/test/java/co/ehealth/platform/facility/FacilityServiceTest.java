package co.ehealth.platform.facility;

import co.ehealth.platform.identity.DuplicateFieldException;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FacilityServiceTest {
    private final FacilityRepository repository = mock(FacilityRepository.class);
    private final FacilityService service = new FacilityService(repository, org.mockito.Mockito.mock(co.ehealth.platform.core.audit.AuditLogService.class));

    @Test void updatesExistingFacilityAndClearsOptionalDetails() {
        UUID id = UUID.randomUUID();
        Facility facility = new Facility("Original", "CL-1", FacilityType.CLINIC);
        facility.setAddress("Old address");
        when(repository.findById(id)).thenReturn(Optional.of(facility));
        when(repository.save(facility)).thenReturn(facility);
        assertSame(facility, service.update(id, "Updated", "CL-1", FacilityType.HOSPITAL, "", "01234", "Weekdays", null));
        assertEquals("Updated", facility.getName());
        assertEquals("", facility.getAddress());
        assertEquals(FacilityType.HOSPITAL, facility.getType());
        assertTrue(facility.isActive());
        verify(repository).existsByCodeAndIdNot("CL-1", id);
    }

    @Test void rejectsAnotherFacilityCodeWithoutChangingExistingDetails() {
        UUID id = UUID.randomUUID();
        Facility facility = new Facility("Original", "CL-1", FacilityType.CLINIC);
        when(repository.findById(id)).thenReturn(Optional.of(facility));
        when(repository.existsByCodeAndIdNot("CL-2", id)).thenReturn(true);
        assertThrows(DuplicateFieldException.class, () -> service.update(id, "Changed", "CL-2", FacilityType.CLINIC, null, null, null, null));
        assertEquals("Original", facility.getName());
        verify(repository, never()).save(any());
    }

    @Test void missingFacilityCannotBeUpdated() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());
        assertThrows(FacilityNotFoundException.class, () -> service.update(id, "Name", "CL-1", FacilityType.CLINIC, null, null, null, null));
        verify(repository, never()).save(any());
    }

    @Test void savesGeofenceCoordinatesAndRadiusWhenFacilityIsUpdated() {
        UUID id = UUID.randomUUID();
        Facility facility = new Facility("Demo Pharmacy", "DEMO-PH", FacilityType.PHARMACY);
        when(repository.findById(id)).thenReturn(Optional.of(facility));
        when(repository.save(facility)).thenReturn(facility);

        Facility saved = service.update(id, "Demo Pharmacy", "DEMO-PH", FacilityType.PHARMACY,
                null, null, null, null, -25.7479, 28.2293, 500);

        assertEquals(-25.7479, saved.getGeofenceLatitude());
        assertEquals(28.2293, saved.getGeofenceLongitude());
        assertEquals(500, saved.getGeofenceRadiusMeters());
        verify(repository).save(facility);
    }

    private static Facility saved(String name, FacilityType type) {
        Facility facility = new Facility(name, name.substring(0, 3).toUpperCase(), type);
        org.springframework.test.util.ReflectionTestUtils.setField(facility, "id", UUID.randomUUID());
        return facility;
    }

    @Test void aClinicDispensesItsOwnPatientsUnlessItIsSetToSendThemElsewhere() {
        Facility clinic = saved("Karen Park Clinic", FacilityType.CLINIC);
        Facility pharmacy = saved("Central Pharmacy", FacilityType.PHARMACY);
        when(repository.findById(clinic.getId())).thenReturn(Optional.of(clinic));
        when(repository.findById(pharmacy.getId())).thenReturn(Optional.of(pharmacy));
        assertSame(clinic, service.dispensingFacilityFor(clinic.getId()));

        when(repository.save(clinic)).thenReturn(clinic);
        service.update(clinic.getId(), clinic.getName(), clinic.getCode(), FacilityType.CLINIC, null, null, null, pharmacy.getId());
        assertSame(pharmacy, service.dispensingFacilityFor(clinic.getId()));

        org.springframework.test.util.ReflectionTestUtils.setField(pharmacy, "active", false);
        DispensingFacilityUnavailableException closed = assertThrows(DispensingFacilityUnavailableException.class,
                () -> service.dispensingFacilityFor(clinic.getId()));
        assertTrue(closed.getMessage().contains("Central Pharmacy, which is closed"));
    }

    @Test void aClinicCanNotSendItsPatientsToOneThatSendsItsOwnElsewhereOrToItself() {
        Facility clinic = saved("Karen Park Clinic", FacilityType.CLINIC);
        Facility satellite = saved("Satellite Clinic", FacilityType.CLINIC);
        Facility pharmacy = saved("Central Pharmacy", FacilityType.PHARMACY);
        for (Facility f : new Facility[] {clinic, satellite, pharmacy}) {
            when(repository.findById(f.getId())).thenReturn(Optional.of(f));
            when(repository.save(f)).thenReturn(f);
        }
        service.update(satellite.getId(), satellite.getName(), satellite.getCode(), FacilityType.CLINIC, null, null, null, pharmacy.getId());
        assertThrows(DispensingFacilityUnavailableException.class, () -> service.update(clinic.getId(), clinic.getName(),
                clinic.getCode(), FacilityType.CLINIC, null, null, null, satellite.getId()));
        service.update(clinic.getId(), clinic.getName(), clinic.getCode(), FacilityType.CLINIC, null, null, null, clinic.getId());
        assertNull(clinic.getDispensingFacilityId());
    }
}
