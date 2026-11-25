package co.ehealth.platform.visit;

// "Reason for visit" captured at the manual token desk. Each maps onto the
// visit's own NEW / FOLLOW_UP type when the visit is created.
public enum VisitReason {
    NEW_PROBLEM(VisitType.NEW),
    FOLLOW_UP(VisitType.FOLLOW_UP),
    MEDICATION_COLLECTION(VisitType.FOLLOW_UP),
    ROUTINE_VISIT(VisitType.NEW);

    private final VisitType visitType;

    VisitReason(VisitType visitType) {
        this.visitType = visitType;
    }

    public VisitType visitType() {
        return visitType;
    }
}
