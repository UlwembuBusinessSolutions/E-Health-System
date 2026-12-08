package co.ehealth.platform.pharmacy.dispensing;

import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.StaffService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.pharmacy.PrescriptionRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DispensingGuardTest {

    @Test
    void snapshotsTheStaffDesignationInsteadOfAnUnrelatedAlphabeticallyFirstRole() {
        PermissionService permissions = mock(PermissionService.class);
        StaffService staff = mock(StaffService.class);
        UserRepository users = mock(UserRepository.class);
        PrescriptionRepository prescriptions = mock(PrescriptionRepository.class);
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);
        when(staff.getLicenseStatus(userId)).thenReturn(new StaffService.LicenseStatus(false, true));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(users.findRoleNames(userId)).thenReturn(List.of("ORG_ADMIN", "PHARMACIST"));
        when(user.getFirstName()).thenReturn("Ari");
        when(user.getLastName()).thenReturn("Pharmacist");
        when(user.getDesignation()).thenReturn("Pharmacist-in-Charge");
        when(user.getSapcNumber()).thenReturn("SAPC-TEST-1");

        DispensingActor actor = new DispensingGuard(permissions, staff, users, prescriptions).requireDispenser(userId);

        assertEquals("Pharmacist-in-Charge", actor.role());
        assertEquals("Ari Pharmacist", actor.name());
        assertEquals("SAPC-TEST-1", actor.sapcNumber());
    }

    @Test
    void prefersThePharmacistRoleWhenNoJobDesignationIsRecorded() {
        PermissionService permissions = mock(PermissionService.class);
        StaffService staff = mock(StaffService.class);
        UserRepository users = mock(UserRepository.class);
        PrescriptionRepository prescriptions = mock(PrescriptionRepository.class);
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);
        when(staff.getLicenseStatus(userId)).thenReturn(new StaffService.LicenseStatus(false, true));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(users.findRoleNames(userId)).thenReturn(List.of("ORG_ADMIN", "PHARMACIST"));
        when(user.getFirstName()).thenReturn("Ari");
        when(user.getLastName()).thenReturn("Pharmacist");
        when(user.getDesignation()).thenReturn(null);

        DispensingActor actor = new DispensingGuard(permissions, staff, users, prescriptions).requireDispenser(userId);

        assertEquals("PHARMACIST", actor.role());
    }
}
