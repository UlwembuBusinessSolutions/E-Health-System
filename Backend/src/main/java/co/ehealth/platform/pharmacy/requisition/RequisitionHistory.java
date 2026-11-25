package co.ehealth.platform.pharmacy.requisition;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

// Writes the requisition's history panel, in the same transaction as the
// change it describes.
@Component
public class RequisitionHistory {

    private final RequisitionEventRepository eventRepository;
    private final Clock clock;

    public RequisitionHistory(RequisitionEventRepository eventRepository, Clock clock) {
        this.eventRepository = eventRepository;
        this.clock = clock;
    }

    public void record(UUID requisitionId, RequisitionEvent.Kind kind, String actorName, String detail) {
        eventRepository.save(new RequisitionEvent(requisitionId, clock.instant(), kind, actorName,
                detail == null ? null : detail.length() > 500 ? detail.substring(0, 500) : detail));
    }
}
