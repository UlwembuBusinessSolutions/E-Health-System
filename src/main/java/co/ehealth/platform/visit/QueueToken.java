package co.ehealth.platform.visit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// RECQ-US-001/002's QueueToken — facilityId is denormalized from the
// parent Visit (not just visitId) so QueueService's own per-facility
// queries (list the active queue, call next) don't need a join for the one
// filter they always apply. tokenNumber resets daily per facility and ticket
// letter, not a real Postgres sequence — QueueService.nextTokenNumber()'s
// own why-note on why a plain count-and-increment is an accepted trade-off
// here, unlike PatientService's MPI generation which genuinely needs
// sequence-level concurrency safety.
//
// visitId is null only for a walk-in issued at the manual token desk before
// they are registered (the REGISTRATION lane); linkVisit() sets it once
// reception registers them.
@Entity
@Table(name = "queue_tokens")
public class QueueToken {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "visit_id")
    private UUID visitId;

    @Column(name = "facility_id", nullable = false)
    private UUID facilityId;

    @Column(name = "token_number", nullable = false)
    private int tokenNumber;

    // The ticket letter (A, C, M, H, O, P). Stored rather than derived so a
    // printed ticket's code never changes; see V61.
    @Column(name = "token_prefix", nullable = false, length = 2)
    private String tokenPrefix;

    @Enumerated(EnumType.STRING)
    @Column(name = "token_type", nullable = false, length = 20)
    private TokenType tokenType;

    // The stream line this token waits in (its code, Settings -> Streams).
    // Same as its visit's stream when it has one; for a walk-in, the stream
    // they will join once registered.
    @Column(name = "service_stream", nullable = false, length = 30)
    private String serviceStream;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TokenPriority priority;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TokenStatus status;

    // RECQ-US-002's "flagged manual for reporting" — the only functional
    // difference between the automatic and manual issuance paths; nothing
    // about queue ordering or calling treats the two differently.
    @Column(name = "is_manual", nullable = false)
    private boolean manual;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "called_at")
    private Instant calledAt;

    @Column(name = "missed_at")
    private Instant missedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancel_reason")
    private String cancelReason;

    @Column(name = "cancelled_by_user_id")
    private UUID cancelledByUserId;

    @Column(name = "issued_by_user_id")
    private UUID issuedByUserId;

    @Column(name = "counter_id")
    private UUID counterId;

    protected QueueToken() {
    }

    public QueueToken(UUID visitId, UUID facilityId, ServiceStream serviceStream, TokenType tokenType,
                       int tokenNumber, TokenPriority priority, boolean manual, Instant issuedAt,
                       UUID issuedByUserId) {
        if (visitId == null && tokenType != TokenType.STANDARD) {
            throw new IllegalArgumentException("Only a standard token can wait for registration");
        }
        this.visitId = visitId;
        this.facilityId = facilityId;
        this.serviceStream = serviceStream.getCode();
        this.tokenType = tokenType;
        this.tokenPrefix = tokenType.prefixFor(serviceStream);
        this.tokenNumber = tokenNumber;
        this.priority = priority;
        this.status = TokenStatus.ISSUED;
        this.manual = manual;
        this.issuedAt = issuedAt;
        this.issuedByUserId = issuedByUserId;
    }

    // What the patient sees on the ticket and hears called: letter plus a
    // three-digit daily number, A004. Numbers past 999 just grow (A1000).
    public static String code(String prefix, int number) {
        return prefix + String.format("%03d", number);
    }

    public String getTokenCode() {
        return code(tokenPrefix, tokenNumber);
    }

    public boolean isAwaitingRegistration() {
        return visitId == null;
    }

    // A walk-in has been registered: attach the visit created for them. The
    // token keeps its number, priority and issuedAt, so they keep their place.
    // Only while the token is still live: a cancelled or completed walk-in
    // isn't waiting for anything any more.
    public void linkVisit(UUID visitId) {
        if (this.visitId != null) {
            throw new InvalidTokenTransitionException(status);
        }
        if (status == TokenStatus.COMPLETED || status == TokenStatus.CANCELLED) {
            throw new InvalidTokenTransitionException(status);
        }
        this.visitId = visitId;
    }

    // Boosting (or demoting) priority in place — deliberately does NOT touch
    // issuedAt or status, unlike issuing a fresh manual token: bumping an
    // already-waiting patient to PRIORITY should move them up the existing
    // queue, not spawn a second row for the same visit sitting alongside
    // the original. Blocked once the token is resolved (COMPLETED/
    // CANCELLED) — nothing about a closed-out token's priority still
    // matters.
    public void updatePriority(TokenPriority priority) {
        if (status == TokenStatus.COMPLETED || status == TokenStatus.CANCELLED) {
            throw new InvalidTokenTransitionException(status);
        }
        this.priority = priority;
    }

    // RECQ-US-004 — "Called" status + call time recorded.
    public void call(Instant at) {
        requireStatus(TokenStatus.ISSUED, TokenStatus.CALLED);
        this.status = TokenStatus.CALLED;
        this.calledAt = at;
    }

    public void call(Instant at, UUID counterId) {
        call(at);
        if (counterId != null) this.counterId = counterId;
    }

    public void assignCounter(UUID counterId) {
        requireStatus(TokenStatus.ISSUED, TokenStatus.ISSUED);
        this.counterId = counterId;
    }

    // The patient didn't respond to the call — a nurse/marshall flags it
    // rather than the token silently sitting as CALLED forever. Only valid
    // from CALLED: you can't miss a call that never happened.
    public void markMissed(Instant at) {
        requireStatus(TokenStatus.CALLED, TokenStatus.MISSED);
        this.status = TokenStatus.MISSED;
        this.missedAt = at;
    }

    // The out-and-back scenario (queue-appointments-plan.md §3.8) — moves
    // straight back to ISSUED without touching priority or issuedAt, so a
    // patient who stepped out (MISSED) or was cancelled in error
    // (CANCELLED) regains exactly the place they'd have had otherwise.
    // Supersedes an earlier recall() that only handled MISSED->ISSUED with
    // no reason captured — removed rather than kept alongside this, since
    // two ways to do the same thing is exactly the kind of thing that
    // drifts out of sync with itself over time.
    public void reactivate() {
        if (status != TokenStatus.MISSED && status != TokenStatus.CANCELLED) {
            throw new InvalidTokenTransitionException(status, TokenStatus.ISSUED);
        }
        this.status = TokenStatus.ISSUED;
        this.missedAt = null;
        this.cancelledAt = null;
        this.cancelReason = null;
        this.cancelledByUserId = null;
    }

    // RECQ-US-005 — service finished. Only valid from CALLED: a token has
    // to have actually been called before it can be marked complete.
    public void complete(Instant at) {
        requireStatus(TokenStatus.CALLED, TokenStatus.COMPLETED);
        this.status = TokenStatus.COMPLETED;
        this.completedAt = at;
    }

    // RECQ-US-005 — cancellable from any non-terminal state (ISSUED,
    // CALLED, or MISSED), always with a mandatory reason for the audit
    // trail. COMPLETED/CANCELLED are terminal: reopening either would
    // rewrite history rather than record a new fact.
    public void cancel(Instant at, String reason, UUID cancelledByUserId) {
        if (status == TokenStatus.COMPLETED || status == TokenStatus.CANCELLED) {
            throw new InvalidTokenTransitionException(status, TokenStatus.CANCELLED);
        }
        this.status = TokenStatus.CANCELLED;
        this.cancelledAt = at;
        this.cancelReason = reason;
        this.cancelledByUserId = cancelledByUserId;
    }

    private void requireStatus(TokenStatus required, TokenStatus target) {
        if (status != required) {
            throw new InvalidTokenTransitionException(status, target);
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getVisitId() {
        return visitId;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public int getTokenNumber() {
        return tokenNumber;
    }

    public String getTokenPrefix() {
        return tokenPrefix;
    }

    public TokenType getTokenType() {
        return tokenType;
    }

    public String getServiceStream() {
        return serviceStream;
    }

    public TokenPriority getPriority() {
        return priority;
    }

    public TokenStatus getStatus() {
        return status;
    }

    public boolean isManual() {
        return manual;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getCalledAt() {
        return calledAt;
    }

    public Instant getMissedAt() {
        return missedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public UUID getCancelledByUserId() {
        return cancelledByUserId;
    }

    public UUID getIssuedByUserId() {
        return issuedByUserId;
    }

    public UUID getCounterId() { return counterId; }
}
