package co.ehealth.platform.visit;

import java.time.Instant;
import java.util.UUID;

// Shared between VisitController (the token a new visit was just issued)
// and QueueController (the active queue list, and whichever token
// callNext()/markMissed()/reactivate()/complete()/cancel() just acted on)
// — same shape either way. tokenCode is what the ticket shows (A004);
// visitId is null while a walk-in waits to be registered.
public record QueueTokenResponse(UUID id, UUID visitId, UUID facilityId, int tokenNumber, String tokenPrefix,
                                  String tokenCode, TokenType tokenType, String serviceStream,
                                  TokenPriority priority, TokenStatus status, boolean manual,
                                  boolean awaitingRegistration, Instant issuedAt, Instant calledAt,
                                  Instant missedAt, Instant completedAt, Instant cancelledAt, String cancelReason,
                                  UUID counterId) {
    static QueueTokenResponse from(QueueToken t) {
        return new QueueTokenResponse(t.getId(), t.getVisitId(), t.getFacilityId(), t.getTokenNumber(),
                t.getTokenPrefix(), t.getTokenCode(), t.getTokenType(), t.getServiceStream(), t.getPriority(),
                t.getStatus(), t.isManual(), t.isAwaitingRegistration(), t.getIssuedAt(), t.getCalledAt(),
                t.getMissedAt(), t.getCompletedAt(), t.getCancelledAt(), t.getCancelReason(), t.getCounterId());
    }
}
