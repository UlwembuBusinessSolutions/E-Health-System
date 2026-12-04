package co.ehealth.platform.identity;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.notification.EmailService;
import co.ehealth.platform.core.security.TemporaryPasswordGenerator;
import co.ehealth.platform.core.tenant.OrganizationRepository;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.facility.FacilityAccessDeniedException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StaffFacilityAssignmentTest {

    private final UserRepository users = mock(UserRepository.class);
    private final StaffService staffService = new StaffService(users, mock(RoleRepository.class),
            mock(UserComplianceDetailsRepository.class), mock(PasswordEncoder.class), mock(AuditLogService.class),
            mock(OrganizationRepository.class), mock(EmailService.class), mock(TemporaryPasswordGenerator.class),
            Clock.systemUTC());

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void savesHomeAndAdditionalFacilityAssignments() {
        UUID staffId = UUID.randomUUID();
        UUID homeFacility = UUID.randomUUID();
        UUID additionalFacility = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        User user = new User("E-100", "staff@example.invalid", "Sample", "Staff", "0123456789", "hash",
                homeFacility, Gender.FEMALE);
        List<UUID> requested = List.of(homeFacility, additionalFacility, additionalFacility);

        when(users.findById(staffId)).thenReturn(Optional.of(user));
        when(users.existsById(staffId)).thenReturn(true);
        when(users.countActiveFacilities(List.of(additionalFacility))).thenReturn(1L);
        when(users.findFacilityIds(staffId)).thenReturn(List.of(homeFacility));
        when(users.findGeozoneCodes(staffId)).thenReturn(List.of());

        List<UUID> saved = staffService.updateFacilityAssignments(staffId, requested, adminId);

        assertEquals(List.of(homeFacility, additionalFacility), saved);
        verify(users).clearFacilities(staffId);
        verify(users).assignFacility(staffId, homeFacility);
        verify(users).assignFacility(staffId, additionalFacility);
    }

    @Test
    void refusesRemovingHomeFacilityOrAssigningInactiveFacilities() {
        UUID staffId = UUID.randomUUID();
        UUID homeFacility = UUID.randomUUID();
        UUID inactiveFacility = UUID.randomUUID();
        User user = new User("E-101", "staff2@example.invalid", "Sample", "Staff", "0123456788", "hash",
                homeFacility, Gender.FEMALE);
        when(users.findById(staffId)).thenReturn(Optional.of(user));
        when(users.existsById(staffId)).thenReturn(true);

        assertThrows(IllegalArgumentException.class,
                () -> staffService.updateFacilityAssignments(staffId, List.of(inactiveFacility), UUID.randomUUID()));
        verify(users, never()).clearFacilities(staffId);

        when(users.findFacilityIds(staffId)).thenReturn(List.of(homeFacility));
        when(users.countActiveFacilities(List.of(inactiveFacility))).thenReturn(0L);
        assertThrows(IllegalArgumentException.class, () -> staffService.updateFacilityAssignments(staffId,
                List.of(homeFacility, inactiveFacility), UUID.randomUUID()));
        verify(users, never()).clearFacilities(staffId);
    }

    @Test
    void permitsKeepingAnExistingInactiveAssignmentSoAdminsCanSaveOtherChanges() {
        UUID staffId = UUID.randomUUID();
        UUID homeFacility = UUID.randomUUID();
        UUID inactiveFacility = UUID.randomUUID();
        User user = new User("E-103", "staff4@example.invalid", "Sample", "Staff", "0123456786", "hash",
                homeFacility, Gender.FEMALE);
        List<UUID> existingAssignments = List.of(homeFacility, inactiveFacility);
        when(users.findById(staffId)).thenReturn(Optional.of(user));
        when(users.existsById(staffId)).thenReturn(true);
        when(users.findFacilityIds(staffId)).thenReturn(existingAssignments);
        when(users.findGeozoneCodes(staffId)).thenReturn(List.of());

        StaffService.FacilityAssignments saved = staffService.updateFacilityAssignments(staffId,
                existingAssignments, List.of(), UUID.randomUUID());

        assertEquals(existingAssignments, saved.facilityIds());
        verify(users).assignFacility(staffId, inactiveFacility);
    }

    @Test
    void savesNormalizedGeozoneAssignmentsAlongsideHomeFacility() {
        UUID staffId = UUID.randomUUID();
        UUID homeFacility = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        User user = new User("E-102", "staff3@example.invalid", "Sample", "Staff", "0123456787", "hash",
                homeFacility, Gender.FEMALE);
        when(users.findById(staffId)).thenReturn(Optional.of(user));
        when(users.existsById(staffId)).thenReturn(true);
        when(users.countActiveFacilities(List.of(homeFacility))).thenReturn(1L);
        when(users.findFacilityIds(staffId)).thenReturn(List.of(homeFacility));
        when(users.findGeozoneCodes(staffId)).thenReturn(List.of());
        when(users.countActiveGeozones(List.of("NORTH"))).thenReturn(1L);

        StaffService.FacilityAssignments saved = staffService.updateFacilityAssignments(staffId,
                List.of(homeFacility), List.of(" north ", "NORTH"), adminId);

        assertEquals(List.of(homeFacility), saved.facilityIds());
        assertEquals(List.of("NORTH"), saved.geozoneCodes());
        verify(users).clearGeozones(staffId);
        verify(users).assignGeozone(staffId, "NORTH");
    }

    @Test
    void deniesFacilityOutsideTheStaffAssignments() {
        UUID staffId = UUID.randomUUID();
        UUID assignedFacility = UUID.randomUUID();
        UUID unassignedFacility = UUID.randomUUID();
        EntityManager entityManager = mock(EntityManager.class);
        Query query = mock(Query.class);
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of(assignedFacility));
        FacilityAccess access = new FacilityAccess(entityManager);

        access.require(staffId, assignedFacility);
        assertThrows(FacilityAccessDeniedException.class, () -> access.require(staffId, unassignedFacility));
    }
}
