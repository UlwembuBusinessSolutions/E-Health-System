package co.ehealth.platform.pharmacy.stock;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

// Locations are never managed by hand. A facility's "Main" store is created
// the first time anything posts against the facility; a demander's location
// the first time stock is issued to it.
@Service
public class PharmacyStockLocationService {

    private static final String MAIN_LOCATION_CODE = "MAIN";
    // Demander codes are DM0001-style; the prefix keeps them apart from store
    // codes in the (facility, code) unique key.
    private static final String DEMANDER_CODE_PREFIX = "D-";

    private final PharmacyStockLocationRepository stockLocationRepository;
    private final Clock clock;

    public PharmacyStockLocationService(PharmacyStockLocationRepository stockLocationRepository, Clock clock) {
        this.stockLocationRepository = stockLocationRepository;
        this.clock = clock;
    }

    @Transactional
    public PharmacyStockLocation getOrCreateMainLocation(UUID facilityId) {
        return stockLocationRepository.findByFacilityIdAndCode(facilityId, MAIN_LOCATION_CODE)
                .orElseGet(() -> stockLocationRepository.save(
                        new PharmacyStockLocation(facilityId, MAIN_LOCATION_CODE, "Main", clock.instant())));
    }

    /** The demander's own stock location, created on first use and renamed when the demander was. */
    @Transactional
    public PharmacyStockLocation getOrCreateDemanderLocation(UUID facilityId, UUID demanderId, String demanderCode,
                                                             String demanderName) {
        PharmacyStockLocation location = stockLocationRepository.findByDemanderId(demanderId)
                .orElseGet(() -> stockLocationRepository.save(PharmacyStockLocation.forDemander(facilityId,
                        demanderId, DEMANDER_CODE_PREFIX + demanderCode, demanderName, clock.instant())));
        if (!location.getName().equals(demanderName)) {
            location.rename(demanderName);
        }
        return location;
    }
}
