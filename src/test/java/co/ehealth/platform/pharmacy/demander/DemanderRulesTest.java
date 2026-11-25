package co.ehealth.platform.pharmacy.demander;

import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionDay;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionFrequency;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.UnitType;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DemanderRulesTest {

    private static DemanderDetails details(UnitType type, String phone, String fax, Integer beds, List<String> ips,
                                           BigDecimal maxValue) {
        return new DemanderDetails(UUID.randomUUID(), type, "  Ward  3B ", null, null, null, null, null,
                UUID.randomUUID(), beds, false, false, null, phone, fax, null, null, null, null, null, null, null,
                null, null, ips, true, true, true, false, false, null, null, maxValue, null);
    }

    @Test
    void cleansAndFillsTshwanesDefaults() {
        DemanderDetails clean = DemanderRules.clean(details(UnitType.WARD, "012 345 6789", null, 24,
                List.of("192.168.1.0/24", "10.0.0.5", "10.0.0.5"), null));
        assertEquals("Ward 3B", clean.name());
        assertEquals("0123456789", clean.phone());
        assertEquals(24, clean.bedCount());
        assertEquals(List.of("10.0.0.5", "192.168.1.0/24"), clean.ipRanges());
        assertEquals(RequisitionFrequency.FORTNIGHTLY, clean.requisitionFrequency());
        assertEquals(RequisitionDay.TUESDAY, clean.requisitionDay());
        assertEquals(new BigDecimal("0.00"), clean.maxRequisitionValue());
    }

    @Test
    void onlyAWardHasABedCount() {
        assertNull(DemanderRules.clean(details(UnitType.ROOM, null, null, 9, List.of(), null)).bedCount());
    }

    @Test
    void phoneFaxIpAndValueAreChecked() {
        assertThrows(PharmacyValidationException.class,
                () -> DemanderRules.clean(details(UnitType.WARD, "012345", null, null, List.of(), null)));
        assertThrows(PharmacyValidationException.class,
                () -> DemanderRules.clean(details(UnitType.WARD, null, "0123456789012", null, List.of(), null)));
        assertThrows(PharmacyValidationException.class,
                () -> DemanderRules.clean(details(UnitType.WARD, null, null, null, List.of("192.168.1.0/33"), null)));
        assertThrows(PharmacyValidationException.class,
                () -> DemanderRules.clean(details(UnitType.WARD, null, null, -1, List.of(), null)));
        assertThrows(PharmacyValidationException.class,
                () -> DemanderRules.clean(details(UnitType.WARD, null, null, null, List.of(), new BigDecimal("-5"))));
    }
}
