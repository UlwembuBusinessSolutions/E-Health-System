package co.ehealth.platform.pharmacy.dispensing;

import co.ehealth.platform.pharmacy.stock.DrugSchedule;
import co.ehealth.platform.pharmacy.PrescriptionStatus;

import co.ehealth.platform.pharmacy.MedicineDirections;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// One prescription line as the pharmacy screens see it. The first ten
// fields are the original shape; the rest describe the stock behind the line.
//
// productId is the product the prescriber chose (null for a legacy free-text line).
// dispensingProductId differs from productId only when the prescriber
// approved a substitute; every lot and stock figure below refers to
// dispensingProductId. Stock fields are empty/null once the line is fully
// dispensed or while no product is known.
public record PrescriptionItemResponse(UUID id, String drugName, String dosage, int quantity,
                                       PrescriptionStatus status, String dispensedByName, String dispensedByRole,
                                       String dispensedBySapcNumber, Instant dispensedAt,
                                       String markedOutOfStockByName, Instant markedOutOfStockAt,
                                       String outOfStockNote, UUID productId, MappingStatus mappingStatus,
                                       String mappedProductName, UUID dispensingProductId,
                                       String dispensingProductName, int dispensedQuantity, int remainingQuantity,
                                       int returnedQuantity, long availableQuantity, StockStatus stockStatus,
                                       LotView suggestedLot, List<LotView> usableLots,
                                       List<LotView> skippedExpiredLots, List<DispensedLotView> dispensedLots,
                                       boolean isScheduled,
                                       DrugSchedule schedule, SubstitutionStatus substitutionStatus,
                                       UUID substituteProductId, String substituteProductName,
                                       MedicineDirections directions) {

    public record LotView(UUID batchId, String lot, LocalDate expiryDate, long available) {
        static LotView of(LotAvailability lot) {
            return new LotView(lot.batchId(), lot.lotNumber(), lot.expiryDate(), lot.available());
        }
    }

    // Actual lots already handed to the patient. Used for batch tracing and labels.
    public record DispensedLotView(UUID batchId, String lot, LocalDate expiryDate, int quantity,
                                   String dispensedByName, String dispensedByRole, String dispensedBySapcNumber) {
    }
}
