package co.ehealth.platform.pharmacy.count;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocation;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocationService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static co.ehealth.platform.pharmacy.count.CountTestFixtures.CLOCK;
import static co.ehealth.platform.pharmacy.count.CountTestFixtures.countedLine;
import static co.ehealth.platform.pharmacy.count.CountTestFixtures.draftCount;
import static co.ehealth.platform.pharmacy.count.CountTestFixtures.ledgerLine;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StockCountServiceTest {

    private final FacilityRepository facilityRepository = mock(FacilityRepository.class);
    private final PharmacyStockLocationService locationService = mock(PharmacyStockLocationService.class);
    private final StockCountScopeResolver scopeResolver = mock(StockCountScopeResolver.class);
    private final PharmacyStockCountRepository countRepository = mock(PharmacyStockCountRepository.class);
    private final PharmacyStockCountLineRepository lineRepository = mock(PharmacyStockCountLineRepository.class);
    private final StockCountLookup lookup = mock(StockCountLookup.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final StockCountService service = new StockCountService(facilityRepository, locationService,
            scopeResolver, countRepository, lineRepository, lookup, auditLogService, CLOCK);

    private final UUID actorId = UUID.randomUUID();

    @Test
    void startingACountIsAuditedWithItsScope() {
        UUID facilityId = UUID.randomUUID();
        UUID locationId = UUID.randomUUID();
        when(facilityRepository.existsById(facilityId)).thenReturn(true);
        PharmacyStockLocation location = mock(PharmacyStockLocation.class);
        when(location.getId()).thenReturn(locationId);
        when(locationService.getOrCreateMainLocation(facilityId)).thenReturn(location);
        when(scopeResolver.resolve(locationId, CountScope.AREA, "Fridge")).thenReturn(List.of(
                new StockCountScopeResolver.ScopedLot(UUID.randomUUID(), UUID.randomUUID(), "LOT-A",
                        LocalDate.of(2027, 5, 31))));
        when(countRepository.save(any(PharmacyStockCount.class))).thenAnswer(invocation -> {
            PharmacyStockCount count = invocation.getArgument(0);
            ReflectionTestUtils.setField(count, "id", UUID.randomUUID());
            return count;
        });

        PharmacyStockCount count = service.start(new StockCountService.StartCountCommand(facilityId,
                CountScope.AREA, " Fridge ", null, true), actorId, "Sipho Dlamini");

        verify(auditLogService).append(eq(actorId), eq(facilityId), eq("STOCK_COUNT_STARTED"),
                eq("PharmacyStockCount"), eq(count.getId().toString()), isNull(),
                eq("{\"scope\":\"AREA\",\"scopeLabel\":\"Fridge\",\"blind\":true,\"lots\":1}"));
    }

    @Test
    void cancellingADraftIsAuditedWithHowMuchHadBeenCounted() {
        PharmacyStockCount count = draftCount(false);
        when(lookup.requireCount(count.getId())).thenReturn(count);
        when(lineRepository.findByCountId(count.getId())).thenReturn(List.of(
                countedLine(count, UUID.randomUUID(), UUID.randomUUID(), 10, 9),
                ledgerLine(count, UUID.randomUUID(), UUID.randomUUID(), "LOT-B")));

        service.cancel(count.getId(), actorId);

        verify(auditLogService).append(eq(actorId), eq(count.getFacilityId()), eq("STOCK_COUNT_CANCELLED"),
                eq("PharmacyStockCount"), eq(count.getId().toString()), isNull(),
                eq("{\"scope\":\"ALL\",\"scopeLabel\":null,\"linesCounted\":1}"));
    }

    @Test
    void cancellingACountTwiceIsOnlyAuditedTheFirstTime() {
        PharmacyStockCount count = draftCount(false);
        count.cancel();
        when(lookup.requireCount(count.getId())).thenReturn(count);

        service.cancel(count.getId(), actorId);

        verifyNoInteractions(auditLogService);
    }
}
