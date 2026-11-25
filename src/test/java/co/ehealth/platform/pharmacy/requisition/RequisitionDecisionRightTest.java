package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.identity.StaffService;
import co.ehealth.platform.pharmacy.demander.Demander;
import co.ehealth.platform.pharmacy.demander.DemanderDetails;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionDay;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionFrequency;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.UnitType;
import co.ehealth.platform.pharmacy.requisition.Requisition.Header;
import co.ehealth.platform.pharmacy.requisition.Requisition.Person;
import co.ehealth.platform.pharmacy.requisition.Requisition.Placement;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// Who may approve or decline: anyone with Pharmacy manage rights, unless the
// demander needs pharmacist authorisation; then only a pharmacist with a
// current SAPC registration who did not raise the requisition.
class RequisitionDecisionRightTest {

    private static final UUID REQUESTER = UUID.randomUUID();
    private static final UUID LICENSED = UUID.randomUUID();
    private static final UUID UNLICENSED = UUID.randomUUID();

    private final StaffService staffService = mock(StaffService.class);
    private final RequisitionApprovalService service = new RequisitionApprovalService(null, null, null, staffService,
            null, null, null, Clock.systemUTC());

    private static Demander ward(boolean requireAuthorisation) {
        return new Demander("DM0001", new DemanderDetails(UUID.randomUUID(), UnitType.WARD, "Maternity Ward", null,
                null, null, null, null, UUID.randomUUID(), 20, false, false, null, null, null, null, null, null, null,
                null, null, null, null, null, List.of(), false, true, requireAuthorisation, false, false,
                RequisitionFrequency.ON_DEMAND, RequisitionDay.TUESDAY, BigDecimal.ZERO, null),
                UUID.randomUUID(), Instant.now());
    }

    private static Requisition requisition() {
        return new Requisition("RQ-000001", UUID.randomUUID(), UUID.randomUUID(),
                new Placement(UUID.randomUUID(), null),
                new Header(RequisitionPriority.ROUTINE, LocalDate.of(2026, 11, 27), null),
                new Person(REQUESTER, "Zanele Khumalo"), Instant.now());
    }

    @Test
    void anyPharmacyManagerMayDecideWhenNoPharmacistIsRequired() {
        assertTrue(service.decisionRight(requisition(), ward(false), REQUESTER).allowed());
    }

    @Test
    void aLicensedPharmacistWhoDidNotRaiseItMayDecideWhenRequired() {
        when(staffService.getLicenseStatus(LICENSED)).thenReturn(new StaffService.LicenseStatus(false, true));
        when(staffService.getLicenseStatus(UNLICENSED)).thenReturn(new StaffService.LicenseStatus(false, false));
        when(staffService.getLicenseStatus(REQUESTER)).thenReturn(new StaffService.LicenseStatus(false, true));

        assertTrue(service.decisionRight(requisition(), ward(true), LICENSED).allowed());
        RequisitionApprovalService.DecisionRight unlicensed = service.decisionRight(requisition(), ward(true), UNLICENSED);
        assertFalse(unlicensed.allowed());
        assertEquals("Only a pharmacist with a current SAPC registration can approve Maternity Ward's requisitions.",
                unlicensed.reason());
        assertEquals("You raised this requisition, so another pharmacist must approve it.",
                service.decisionRight(requisition(), ward(true), REQUESTER).reason());
    }
}
