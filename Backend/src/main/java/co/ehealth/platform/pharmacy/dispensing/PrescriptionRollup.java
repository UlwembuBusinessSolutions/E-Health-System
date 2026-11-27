package co.ehealth.platform.pharmacy.dispensing;

import co.ehealth.platform.core.security.CurrentStaff;
import co.ehealth.platform.pharmacy.Prescription;
import co.ehealth.platform.pharmacy.PrescriptionItemRepository;
import co.ehealth.platform.pharmacy.PrescriptionRepository;
import co.ehealth.platform.pharmacy.PrescriptionStatus;
import co.ehealth.platform.visit.QueueService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

// A prescription's status is never set directly; it is recomputed from its
// items after every item-level action (Prescription.recomputeStatus()).
//
// Once nothing on it is left to dispense (DISPENSED, or OUT_OF_STOCK: the
// rest was not dispensed), the patient's pharmacy ticket is closed, however
// the pharmacist got there (the dispensing order, one item at a time, the
// hand-over). The queue is optional so unit tests can build this alone.
@Component
public class PrescriptionRollup {

    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionItemRepository itemRepository;
    private QueueService queue;

    public PrescriptionRollup(PrescriptionRepository prescriptionRepository,
                               PrescriptionItemRepository itemRepository) {
        this.prescriptionRepository = prescriptionRepository;
        this.itemRepository = itemRepository;
    }

    @Autowired(required = false)
    void setQueue(QueueService queue) {
        this.queue = queue;
    }

    public void refresh(Prescription prescription) {
        prescription.recomputeStatus(itemRepository.findByPrescriptionId(prescription.getId()));
        prescriptionRepository.save(prescription);
        boolean settled = prescription.getStatus() == PrescriptionStatus.DISPENSED
                || prescription.getStatus() == PrescriptionStatus.OUT_OF_STOCK;
        if (settled && queue != null) {
            queue.completeAtPharmacy(prescription.getVisitId(), CurrentStaff.userId());
        }
    }
}
