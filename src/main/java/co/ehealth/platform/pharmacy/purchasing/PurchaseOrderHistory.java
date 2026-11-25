package co.ehealth.platform.pharmacy.purchasing;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

// Writes an order's history timeline, in the same transaction as the change
// it describes.
@Component
class PurchaseOrderHistory {

    private static final int MAX_DETAIL = 1000;

    private final PurchaseOrderEventRepository eventRepository;
    private final Clock clock;

    PurchaseOrderHistory(PurchaseOrderEventRepository eventRepository, Clock clock) {
        this.eventRepository = eventRepository;
        this.clock = clock;
    }

    void record(UUID orderId, PurchaseOrderEvent.Kind kind, String actorName, String detail) {
        String trimmed = detail == null || detail.length() <= MAX_DETAIL ? detail : detail.substring(0, MAX_DETAIL);
        eventRepository.save(new PurchaseOrderEvent(orderId, clock.instant(), kind, actorName, trimmed));
    }
}
