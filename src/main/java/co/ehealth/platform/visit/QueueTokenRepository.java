package co.ehealth.platform.visit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QueueTokenRepository extends JpaRepository<QueueToken, UUID> {

    List<QueueToken> findByVisitIdIn(List<UUID> visitIds);

    long countByFacilityIdAndCounterIdAndStatus(UUID facilityId, UUID counterId, TokenStatus status);

    long countByFacilityIdAndCounterIdAndCalledAtBetween(UUID facilityId, UUID counterId, Instant start, Instant end);

    long countByCounterIdAndStatus(UUID counterId, TokenStatus status);

    Optional<QueueToken> findFirstByFacilityIdAndCounterIdAndStatusOrderByCalledAtDesc(
            UUID facilityId, UUID counterId, TokenStatus status);

    long countByFacilityIdAndCounterIdIsNullAndStatus(UUID facilityId, TokenStatus status);

    // QueueService.nextTokenNumber()'s daily-reset-per-facility — counts
    // today's tokens for this facility so far, not a real sequence (this
    // entity's own why-note on that trade-off).
    // Counted per ticket letter as well (A001, A002, C001 ...): each stream and
    // the pharmacy number their own tokens.
    long countByFacilityIdAndTokenPrefixAndIssuedAtBetween(UUID facilityId, String tokenPrefix, Instant startOfDay,
            Instant endOfDay);

    // Waiting tickets remain callable across midnight until explicitly resolved.
    // EMERGENCY, then PRIORITY, then NORMAL via an explicit CASE (not relying
    // on TokenPriority's string ordering to coincidentally sort correctly),
    // ties broken by earliest issue time.
    @Query("SELECT qt FROM QueueToken qt WHERE qt.facilityId = :facilityId AND qt.status = 'ISSUED' "
            + "AND qt.issuedAt < :endOfDay "
            + "ORDER BY CASE qt.priority WHEN 'EMERGENCY' THEN 0 WHEN 'PRIORITY' THEN 1 ELSE 2 END, qt.issuedAt ASC")
    List<QueueToken> findCallableQueue(@Param("facilityId") UUID facilityId,
            @Param("endOfDay") Instant endOfDay);

    // QueueService.callNext()'s actual claim — deliberately separate from
    // findCallableQueue() above, which is a plain, unlocked read (fine for
    // "is this token in the callable list" checks and for the display
    // list, but not safe as the basis for a write). Without row locking,
    // two concurrent "call next" requests (two reception counters clicking
    // at once) can both read the same head-of-queue token before either
    // commits its UPDATE, and both end up calling the same patient to two
    // different counters while the next person in line gets skipped this
    // round entirely — a real race, not a hypothetical one, and exactly
    // the "two simultaneous call-next requests never return the same
    // token" guarantee this queue needs. `FOR UPDATE SKIP LOCKED` is
    // Postgres's standard safe-queue-claim idiom: a concurrent transaction
    // already holding a lock on a row has that row excluded from this
    // SELECT rather than blocking on it, so two concurrent callers claim
    // two different tokens instead of one blocking behind the other for no
    // reason (and, unlike a bare row lock, never contend over rows neither
    // of them is even trying to claim). A native query, not JPQL — Spring
    // Data JPA's @Lock only reaches plain `FOR UPDATE`, with no portable
    // way to add SKIP LOCKED, so this is hand-written SQL against the
    // actual queue_tokens columns; `SELECT *` hydrates the entity because
    // the projection is exactly the columns QueueToken already maps.
    //
    // lane narrows the claim to one line (QueueLane's names): REGISTRATION =
    // walk-ins without a visit yet, PHARMACY = pharmacy tokens, anything else
    // = that stream's REGISTERED standard tokens: unlike the list filter
    // (QueueLane.shows()), calling the next person in a stream skips walk-ins,
    // who must register before they can be seen. NULL calls the next person
    // in any line, walk-ins included.
    // The CASTs let Postgres type the parameter when it is NULL.
    @Query(value = "SELECT * FROM queue_tokens WHERE facility_id = :facilityId AND status = 'ISSUED' "
            + "AND issued_at < :endOfDay "
            + "AND (CAST(:lane AS VARCHAR) IS NULL "
            + "OR (CAST(:lane AS VARCHAR) = 'REGISTRATION' AND visit_id IS NULL) "
            + "OR (CAST(:lane AS VARCHAR) = 'PHARMACY' AND token_type = 'PHARMACY') "
            + "OR (token_type = 'STANDARD' AND visit_id IS NOT NULL AND service_stream = CAST(:lane AS VARCHAR))) "
            + "ORDER BY CASE priority WHEN 'EMERGENCY' THEN 0 WHEN 'PRIORITY' THEN 1 ELSE 2 END, issued_at ASC "
            + "LIMIT 1 FOR UPDATE SKIP LOCKED", nativeQuery = true)
    Optional<QueueToken> claimNextCallable(@Param("facilityId") UUID facilityId,
            @Param("endOfDay") Instant endOfDay,
            @Param("lane") String lane);

    @Query(value = "SELECT * FROM queue_tokens WHERE facility_id = :facilityId AND status = 'ISSUED' "
            + "AND issued_at < :endOfDay AND (CAST(:lane AS VARCHAR) IS NULL "
            + "OR (CAST(:lane AS VARCHAR) = 'REGISTRATION' AND visit_id IS NULL) "
            + "OR (CAST(:lane AS VARCHAR) = 'PHARMACY' AND token_type = 'PHARMACY') "
            + "OR (token_type = 'STANDARD' AND visit_id IS NOT NULL AND service_stream = CAST(:lane AS VARCHAR))) "
            + "AND (CAST(:counterId AS UUID) IS NULL OR counter_id = :counterId) "
            + "ORDER BY CASE priority WHEN 'EMERGENCY' THEN 0 WHEN 'PRIORITY' THEN 1 ELSE 2 END, issued_at ASC "
            + "LIMIT 1 FOR UPDATE SKIP LOCKED", nativeQuery = true)
    Optional<QueueToken> claimNextCallableForCounter(@Param("facilityId") UUID facilityId,
            @Param("endOfDay") Instant endOfDay, @Param("lane") String lane, @Param("counterId") UUID counterId);

    // Today includes unfinished tickets from earlier days. Historical dates
    // remain exact issue-date searches; completed/cancelled older tickets
    // never carry forward. Filtering and pagination happen after enrichment.
    @Query("SELECT qt FROM QueueToken qt WHERE qt.facilityId = :facilityId "
            + "AND qt.issuedAt < :endOfDay AND (qt.issuedAt >= :startOfDay "
            + "OR (:includeUnfinished = true AND qt.status IN ('ISSUED', 'CALLED', 'MISSED'))) "
            + "ORDER BY CASE qt.status WHEN 'CALLED' THEN 0 WHEN 'ISSUED' THEN 1 ELSE 2 END, "
            + "CASE qt.priority WHEN 'EMERGENCY' THEN 0 WHEN 'PRIORITY' THEN 1 ELSE 2 END, qt.issuedAt ASC")
    List<QueueToken> findFacilityQueue(@Param("facilityId") UUID facilityId, @Param("startOfDay") Instant startOfDay,
            @Param("endOfDay") Instant endOfDay, @Param("includeUnfinished") boolean includeUnfinished);

    // QueueService.transferVisitToFacility() — there's no other caller that
    // needs "the" token for a visit rather than a facility's whole day, so
    // this is the one place that looks a token up this way. A visit
    // normally has exactly one token for its whole life (recall mutates the
    // same row rather than issuing a new one); ordering by issuedAt desc is
    // just a safety margin for the rare case of more than one.
    Optional<QueueToken> findFirstByVisitIdOrderByIssuedAtDesc(UUID visitId);

    // Add New Visit: a ticket this patient is still holding at this facility
    // (waiting, called or missed), including overnight, so a second visit isn't opened.
    @Query("SELECT qt FROM QueueToken qt WHERE qt.facilityId = :facilityId "
            + "AND qt.issuedAt < :endOfDay AND qt.status IN :statuses "
            + "AND qt.visitId IN (SELECT v.id FROM Visit v WHERE v.patientId = :patientId) "
            + "ORDER BY qt.issuedAt DESC")
    List<QueueToken> findPatientOpenTokens(@Param("patientId") UUID patientId, @Param("facilityId") UUID facilityId,
            @Param("endOfDay") Instant endOfDay,
            @Param("statuses") List<TokenStatus> statuses);
}
