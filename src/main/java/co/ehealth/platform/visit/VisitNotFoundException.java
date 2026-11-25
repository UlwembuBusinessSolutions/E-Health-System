package co.ehealth.platform.visit;

// A visit id that doesn't exist (QueueService, VisitService).
public class VisitNotFoundException extends RuntimeException {
    public VisitNotFoundException() {
        super("Unknown visit");
    }
}
