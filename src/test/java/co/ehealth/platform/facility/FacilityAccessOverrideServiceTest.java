package co.ehealth.platform.facility;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.identity.UserStatus;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FacilityAccessOverrideServiceTest {
    private final FacilityAccessOverrideRepository overrides = mock(FacilityAccessOverrideRepository.class);
    private final FacilityRepository facilities = mock(FacilityRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final FacilityAccess facilityAccess = mock(FacilityAccess.class);
    private final AuditLogService auditLog = mock(AuditLogService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-03T10:00:00Z"), ZoneOffset.UTC);
    private final FacilityAccessOverrideService service = new FacilityAccessOverrideService(
            overrides, facilities, users, facilityAccess, auditLog, clock);

    @Test
    void grantsExpiringAccessForAStatedReasonAndAuditsIt() {
        UUID staffId = UUID.randomUUID();
        UUID facilityId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID overrideId = UUID.randomUUID();
        User user = mock(User.class);
        Facility facility = mock(Facility.class);
        when(users.findById(staffId)).thenReturn(Optional.of(user));
        when(user.getStatus()).thenReturn(UserStatus.ACTIVE);
        when(facilities.findById(facilityId)).thenReturn(Optional.of(facility));
        when(facility.isActive()).thenReturn(true);
        when(facilityAccess.isAssigned(staffId, facilityId)).thenReturn(false);
        when(overrides.save(any(FacilityAccessOverride.class))).thenAnswer(invocation -> {
            FacilityAccessOverride saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", overrideId);
            return saved;
        });

        FacilityAccessOverride result = service.grant(staffId, facilityId, adminId,
                "Cover the evening shift at this clinic", 120);

        assertEquals(overrideId, result.getId());
        assertEquals(Instant.parse("2026-12-03T12:00:00Z"), result.getExpiresAt());
        assertEquals("Cover the evening shift at this clinic", result.getReason());
        verify(auditLog).append(eq(adminId), eq(facilityId), eq("FACILITY_TEMP_ACCESS_GRANTED"),
                eq("FacilityAccessOverride"), eq(overrideId.toString()), eq(null), any());
    }

    @Test
    void requiresAReasonAndBoundsTheOverrideDuration() {
        UUID staffId = UUID.randomUUID();
        UUID facilityId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        assertThrows(IllegalArgumentException.class,
                () -> service.grant(staffId, facilityId, adminId, "", 120));
        assertThrows(IllegalArgumentException.class,
                () -> service.grant(staffId, facilityId, adminId, "Emergency shift coverage", 9 * 60));
    }
}
