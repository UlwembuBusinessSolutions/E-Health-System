package co.ehealth.platform.pharmacy;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplierProductRepository;
import co.ehealth.platform.pharmacy.supplier.SupplierProductLinkService;
import co.ehealth.platform.pharmacy.supplier.SupplierService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// Linking and unlinking are idempotent, so only a call that really changes
// the order list is audited.
class SupplierProductLinkServiceTest {

    private final SupplierService supplierService = mock(SupplierService.class);
    private final PharmacySupplierProductRepository linkRepository = mock(PharmacySupplierProductRepository.class);
    private final PharmacyProductRepository productRepository = mock(PharmacyProductRepository.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final SupplierProductLinkService service = new SupplierProductLinkService(supplierService,
            linkRepository, productRepository, auditLogService, PharmacyTestData.CLOCK);

    private final UUID actorId = UUID.randomUUID();
    private PharmacySupplier cipla;
    private PharmacyProduct amoxicillin;

    @BeforeEach
    void setUp() {
        cipla = PharmacyTestData.supplier("Cipla Medpro");
        amoxicillin = PharmacyTestData.lotTrackedProduct("AMOX-500", "Amoxicillin 500 mg");
        when(supplierService.get(cipla.getId())).thenReturn(cipla);
        when(productRepository.findById(amoxicillin.getId())).thenReturn(Optional.of(amoxicillin));
    }

    private String details() {
        return "{\"supplier\":\"Cipla Medpro\",\"productCode\":\"AMOX-500\",\"productId\":\""
                + amoxicillin.getId() + "\"}";
    }

    @Test
    void linkingANewProductIsAudited() {
        when(linkRepository.existsById(any())).thenReturn(false);

        service.link(cipla.getId(), amoxicillin.getId(), actorId);

        verify(auditLogService).append(eq(actorId), isNull(), eq("PRODUCT_LINKED_TO_SUPPLIER"),
                eq("PharmacySupplier"), eq(cipla.getId().toString()), isNull(), eq(details()));
    }

    @Test
    void linkingAProductAlreadyOnTheListIsNotAudited() {
        when(linkRepository.existsById(any())).thenReturn(true);

        service.link(cipla.getId(), amoxicillin.getId(), actorId);

        verifyNoInteractions(auditLogService);
    }

    @Test
    void unlinkingALinkedProductIsAudited() {
        when(linkRepository.existsById(any())).thenReturn(true);

        service.unlink(cipla.getId(), amoxicillin.getId(), actorId);

        verify(auditLogService).append(eq(actorId), isNull(), eq("PRODUCT_UNLINKED_FROM_SUPPLIER"),
                eq("PharmacySupplier"), eq(cipla.getId().toString()), isNull(), eq(details()));
    }

    @Test
    void unlinkingAProductThatWasNeverLinkedIsNotAudited() {
        when(linkRepository.existsById(any())).thenReturn(false);

        service.unlink(cipla.getId(), amoxicillin.getId(), actorId);

        verifyNoInteractions(auditLogService);
    }
}
