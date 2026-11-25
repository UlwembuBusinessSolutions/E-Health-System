package co.ehealth.platform.pharmacy.stock;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.PharmacyTestData;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplierRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PharmacyProductServiceTest {

    private final PharmacyProductRepository productRepository = mock(PharmacyProductRepository.class);
    private final PharmacyFacilityProductRepository facilityProductRepository =
            mock(PharmacyFacilityProductRepository.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final PharmacyProductService service = new PharmacyProductService(productRepository,
            facilityProductRepository, mock(PharmacyStockAccountRepository.class),
            mock(PharmacySupplierRepository.class), auditLogService, PharmacyTestData.CLOCK);

    private final UUID actorId = UUID.randomUUID();
    private final UUID facilityId = UUID.randomUUID();
    private PharmacyProduct amoxicillin;

    @BeforeEach
    void setUp() {
        amoxicillin = PharmacyTestData.lotTrackedProduct("AMOX-500", "Amoxicillin 500 mg");
        when(productRepository.findById(amoxicillin.getId())).thenReturn(Optional.of(amoxicillin));
        when(productRepository.save(any(PharmacyProduct.class))).thenAnswer(invocation -> {
            PharmacyProduct product = invocation.getArgument(0);
            if (product.getId() == null) {
                ReflectionTestUtils.setField(product, "id", UUID.randomUUID());
            }
            return product;
        });
    }

    private PharmacyProduct rename(String newName, AssortmentLevels levels) {
        return service.updateDetails(amoxicillin.getId(), newName, null, null, null, null, null, null, null, null,
                false, null, levels, actorId, "Thandi Nkosi");
    }

    @Test
    void creatingAProductIsAuditedAtTheFacilityItWasAddedFrom() {
        PharmacyProduct created = service.create("PARA-500", "Paracetamol 500 mg", null, null, null,
                StockCategory.MEDICINE, StockBaseUnit.TABLET, null, null, null, true, true, null,
                new ProductHandling(false, null, false, null), facilityId, null, null, actorId, "Thandi Nkosi");

        ArgumentCaptor<String> details = ArgumentCaptor.forClass(String.class);
        verify(auditLogService).append(eq(actorId), eq(facilityId), eq("PHARMACY_PRODUCT_CREATED"),
                eq("PharmacyProduct"), eq(created.getId().toString()), isNull(), details.capture());
        assertTrue(details.getValue().startsWith("{\"code\":\"PARA-500\",\"name\":\"Paracetamol 500 mg\""));
    }

    @Test
    void editIsAuditedWithOnlyTheFieldsThatChangedPlusTheCode() {
        rename("Amoxicillin 500 mg capsules", AssortmentLevels.NONE);

        verify(auditLogService).append(eq(actorId), isNull(), eq("PHARMACY_PRODUCT_UPDATED"), eq("PharmacyProduct"),
                eq(amoxicillin.getId().toString()),
                eq("{\"code\":\"AMOX-500\",\"name\":\"Amoxicillin 500 mg\"}"),
                eq("{\"code\":\"AMOX-500\",\"name\":\"Amoxicillin 500 mg capsules\"}"));
    }

    @Test
    void levelChangesAreAuditedAtTheFacilityWhoseLevelsChanged() {
        PharmacyFacilityProduct assortment = new PharmacyFacilityProduct(amoxicillin.getId(), facilityId, 10, 50,
                PharmacyTestData.CLOCK.instant());
        when(facilityProductRepository.findByProductIdAndFacilityId(amoxicillin.getId(), facilityId))
                .thenReturn(Optional.of(assortment));

        rename("Amoxicillin 500 mg", new AssortmentLevels(facilityId, 20, 50));

        verify(auditLogService).append(eq(actorId), eq(facilityId), eq("PHARMACY_PRODUCT_UPDATED"),
                eq("PharmacyProduct"), eq(amoxicillin.getId().toString()),
                eq("{\"code\":\"AMOX-500\",\"reorderThreshold\":10}"),
                eq("{\"code\":\"AMOX-500\",\"reorderThreshold\":20}"));
    }

    @Test
    void archivingAndReactivatingAreAuditedWithoutAFacility() {
        service.archive(amoxicillin.getId(), actorId, "Thandi Nkosi");
        service.reactivate(amoxicillin.getId(), actorId, "Thandi Nkosi");

        String details = "{\"code\":\"AMOX-500\",\"name\":\"Amoxicillin 500 mg\"}";
        verify(auditLogService).append(eq(actorId), isNull(), eq("PHARMACY_PRODUCT_ARCHIVED"), eq("PharmacyProduct"),
                eq(amoxicillin.getId().toString()), isNull(), eq(details));
        verify(auditLogService).append(eq(actorId), isNull(), eq("PHARMACY_PRODUCT_REACTIVATED"),
                eq("PharmacyProduct"), eq(amoxicillin.getId().toString()), isNull(), eq(details));
    }
}
