package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.identity.StaffService;
import org.springframework.stereotype.Component;

import java.util.UUID;

// Who may decide (approve or decline) an order waiting for approval: a
// pharmacist with a current SAPC registration who did not raise it. Tshwane
// gives this to whoever has the Purchase Order menu (its Area Pharmacist),
// including the person who raised the order. Only the person who raised a
// draft can change or send it (PurchaseOrderService), so "did not raise it"
// also means "did not write it".
@Component
public class PurchaseOrderApprovers {

    /** Whether this person may approve or decline; reason says why not. */
    public record DecisionRight(boolean allowed, String reason) {
    }

    private final StaffService staffService;

    public PurchaseOrderApprovers(StaffService staffService) {
        this.staffService = staffService;
    }

    public DecisionRight decisionRight(PurchaseOrder order, UUID actorId) {
        if (order.getCreatedBy().equals(actorId)) {
            return new DecisionRight(false, "You raised this order, so another pharmacist must approve it.");
        }
        if (!staffService.getLicenseStatus(actorId).canDispense()) {
            return new DecisionRight(false,
                    "Only a pharmacist with a current SAPC registration can approve purchase orders.");
        }
        return new DecisionRight(true, null);
    }
}
