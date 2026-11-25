package co.ehealth.platform.pharmacy.count;

import org.springframework.stereotype.Component;

import java.util.UUID;

// Tshwane locks requisitions, orders and receiving at every clinic while one
// stock take is open. Here only the store being counted is locked: stock may
// not be issued from it, or posted into it, until its count is posted or
// cancelled, so the count's expected quantities stay true.
@Component
public class StockCountLock {

    private final PharmacyStockCountRepository countRepository;

    public StockCountLock(PharmacyStockCountRepository countRepository) {
        this.countRepository = countRepository;
    }

    public boolean isCounting(UUID locationId) {
        return countRepository.existsByLocationIdAndStatus(locationId, CountStatus.DRAFT);
    }

    public void ensureNotCounting(UUID locationId) {
        if (isCounting(locationId)) {
            throw new StockLocationCountingException();
        }
    }
}
