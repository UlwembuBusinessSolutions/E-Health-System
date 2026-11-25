package co.ehealth.platform.pharmacy.requisition;

// Tshwane's Draft → Submitted → Approved / Declined → Issued, plus
// PART_ISSUED (something was issued, more is still owed) and CANCELLED (the
// requester withdrew it before a decision). ISSUED means nothing is owed any
// more: everything approved went out, or what was left was closed on purpose.
public enum RequisitionStatus {
    DRAFT, SUBMITTED, APPROVED, PART_ISSUED, ISSUED, DECLINED, CANCELLED;

    public boolean awaitsIssue() {
        return this == APPROVED || this == PART_ISSUED;
    }
}
