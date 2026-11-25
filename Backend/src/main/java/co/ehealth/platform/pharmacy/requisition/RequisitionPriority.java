package co.ehealth.platform.pharmacy.requisition;

// Tshwane's Routine / Urgent / Emergency. The issue queue serves Emergency
// first, then Urgent, then the longest waiting.
public enum RequisitionPriority {
    ROUTINE, URGENT, EMERGENCY;

    public boolean isUrgent() {
        return this != ROUTINE;
    }

    public String label() {
        return switch (this) {
            case ROUTINE -> "Routine";
            case URGENT -> "Urgent";
            case EMERGENCY -> "Emergency";
        };
    }
}
