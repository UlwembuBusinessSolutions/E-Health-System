package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.pharmacy.PharmacyTestData;
import co.ehealth.platform.pharmacy.demander.CostCentreRepository;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Header;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.LineInput;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderProducts.ProductFacts;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderRules.StockLevels;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import co.ehealth.platform.pharmacy.supplier.SupplierService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// What an order waiting on approval or posting is checked against again: a
// supplier or product switched off in the meantime.
class PurchaseOrderChecksTest {

    private final SupplierService supplierService = mock(SupplierService.class);
    private final PurchaseOrderProducts products = mock(PurchaseOrderProducts.class);
    private final PurchaseOrderChecks checks = new PurchaseOrderChecks(supplierService,
            mock(CostCentreRepository.class), products);

    private final UUID clinicId = UUID.randomUUID();
    private final UUID stillSold = UUID.randomUUID();
    private final UUID discontinued = UUID.randomUUID();
    private PharmacySupplier supplier;
    private PurchaseOrder order;

    @BeforeEach
    void setUp() {
        supplier = PharmacyTestData.supplier("Cipla Medpro");
        when(supplierService.get(supplier.getId())).thenReturn(supplier);
        order = new PurchaseOrder("PO-000001", clinicId, supplier.getId(), null,
                new Header(OrderType.DEPOT, null, null, null, BigDecimal.ZERO, null),
                List.of(new LineInput(stillSold, 2, 28, BigDecimal.TEN, null),
                        new LineInput(discontinued, 3, 1, BigDecimal.ONE, null)),
                new Person(UUID.randomUUID(), "Precious Nkuna"), PharmacyTestData.CLOCK.instant());
        order.getLines().forEach(line -> ReflectionTestUtils.setField(line, "id", UUID.randomUUID()));
        StockLevels levels = new StockLevels(0, 0, null, null);
        when(products.facts(eq(clinicId), anyCollection(), any())).thenReturn(Map.of(
                stillSold, new ProductFacts(stillSold, "Abacavir", "ARV1010", true, 28, BigDecimal.TEN, levels),
                discontinued, new ProductFacts(discontinued, "Stavudine", "ARV0001", false, 1, BigDecimal.ONE, levels)));
    }

    private Map<UUID, Integer> approving(int stillSoldPacks, int discontinuedPacks) {
        return Map.of(order.getLines().get(0).getId(), stillSoldPacks, order.getLines().get(1).getId(),
                discontinuedPacks);
    }

    @Test
    void aProductSwitchedOffAfterSendingCanBeApprovedAtZeroPacks() {
        checks.requireApprovable(order, approving(2, 0));
    }

    @Test
    void aProductSwitchedOffAfterSendingCanNotBeApprovedAtMoreThanZero() {
        PharmacyValidationException refused = assertThrows(PharmacyValidationException.class,
                () -> checks.requireApprovable(order, approving(2, 1)));
        assertTrue(refused.getMessage().startsWith("Stavudine is no longer active"));
        assertTrue(refused.getMessage().contains("Approve 0 packs of it, or decline the order."));
    }

    @Test
    void aSupplierSwitchedOffAfterApprovalCanNotBePostedTo() {
        checks.requirePostable(order);
        supplier.archive(PharmacyTestData.CLOCK.instant());
        assertThrows(PharmacyValidationException.class, () -> checks.requirePostable(order));
        assertThrows(PharmacyValidationException.class, () -> checks.requireApprovable(order, approving(2, 0)));
    }
}
