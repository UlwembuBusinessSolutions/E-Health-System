package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.identity.StaffService;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Header;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.LineInput;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// Who may approve or decline: a pharmacist with a current SAPC registration
// who did not raise the order. Tshwane lets the person who raised it approve it.
class PurchaseOrderApproversTest {

    private static final UUID BUYER = UUID.randomUUID();
    private static final UUID LICENSED = UUID.randomUUID();
    private static final UUID UNLICENSED = UUID.randomUUID();

    private final StaffService staffService = mock(StaffService.class);
    private final PurchaseOrderApprovers service = new PurchaseOrderApprovers(staffService);

    private static PurchaseOrder order() {
        return new PurchaseOrder("PO-000001", UUID.randomUUID(), UUID.randomUUID(), null,
                new Header(OrderType.DEPOT, null, null, null, BigDecimal.ZERO, null),
                List.of(new LineInput(UUID.randomUUID(), 1, 28, BigDecimal.TEN, null)),
                new Person(BUYER, "Precious Nkuna"), Instant.now());
    }

    @Test
    void thePersonWhoRaisedTheOrderCanNotApproveItEvenWithARegistration() {
        when(staffService.getLicenseStatus(BUYER)).thenReturn(new StaffService.LicenseStatus(false, true));
        var right = service.decisionRight(order(), BUYER);
        assertFalse(right.allowed());
        assertEquals("You raised this order, so another pharmacist must approve it.", right.reason());
    }

    @Test
    void someoneWithoutACurrentSapcRegistrationCanNotApprove() {
        when(staffService.getLicenseStatus(UNLICENSED)).thenReturn(new StaffService.LicenseStatus(true, false));
        var right = service.decisionRight(order(), UNLICENSED);
        assertFalse(right.allowed());
        assertTrue(right.reason().contains("SAPC"));
    }

    @Test
    void anotherRegisteredPharmacistMayApprove() {
        when(staffService.getLicenseStatus(LICENSED)).thenReturn(new StaffService.LicenseStatus(false, true));
        assertTrue(service.decisionRight(order(), LICENSED).allowed());
    }
}
