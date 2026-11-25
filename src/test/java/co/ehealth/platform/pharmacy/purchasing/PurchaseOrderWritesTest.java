package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// Two saves racing for one voucher, or a retried create, get a message to act
// on rather than a generic conflict.
class PurchaseOrderWritesTest {

    private final PurchaseOrderRepository repository = mock(PurchaseOrderRepository.class);
    private final PurchaseOrder order = mock(PurchaseOrder.class);

    private void clashOn(String constraint) {
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("could not execute statement",
                new SQLException("duplicate key value violates unique constraint \"" + constraint + "\"")));
    }

    @Test
    void aVoucherTakenAtTheSameMomentIsReportedAsAVoucherClash() {
        when(order.getVoucherNumber()).thenReturn("ULWPO7");
        clashOn("uq_pharmacy_purchase_orders_voucher");
        PharmacyValidationException e = assertThrows(PharmacyValidationException.class,
                () -> PurchaseOrderWrites.saveNow(repository, order));
        assertTrue(e.getMessage().contains("ULWPO7 is already used"));
    }

    @Test
    void aCreateRetriedWhileTheFirstIsInFlightSaysTheOrderAlreadyExists() {
        clashOn("uq_pharmacy_purchase_orders_request");
        assertThrows(InvalidPurchaseOrderException.class, () -> PurchaseOrderWrites.saveNow(repository, order));
    }

    @Test
    void anyOtherClashIsLeftAlone() {
        clashOn("uq_something_else");
        assertThrows(DataIntegrityViolationException.class, () -> PurchaseOrderWrites.saveNow(repository, order));
    }

    @Test
    void aCleanSaveReturnsTheOrder() {
        when(repository.saveAndFlush(order)).thenReturn(order);
        assertSame(order, PurchaseOrderWrites.saveNow(repository, order));
    }
}
