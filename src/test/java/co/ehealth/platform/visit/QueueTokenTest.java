package co.ehealth.platform.visit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class QueueTokenTest {

    private QueueToken newToken() {
        return new QueueToken(UUID.randomUUID(), UUID.randomUUID(), TestStreams.GENERAL, TokenType.STANDARD, 1,
                TokenPriority.NORMAL, false, Instant.parse("2026-09-03T08:00:00Z"), UUID.randomUUID());
    }

    private QueueToken walkInToken() {
        return new QueueToken(null, UUID.randomUUID(), TestStreams.CHRONIC_CARE, TokenType.STANDARD, 7,
                TokenPriority.NORMAL, true, Instant.parse("2026-09-03T08:00:00Z"), UUID.randomUUID());
    }

    @Test
    void ticketCodeIsTheStreamLetterAndAThreeDigitNumber() {
        QueueToken acute = new QueueToken(UUID.randomUUID(), UUID.randomUUID(), TestStreams.GENERAL,
                TokenType.STANDARD, 4, TokenPriority.EMERGENCY, true, Instant.now(), UUID.randomUUID());
        QueueToken pharmacy = new QueueToken(UUID.randomUUID(), UUID.randomUUID(), TestStreams.CHRONIC_CARE,
                TokenType.PHARMACY, 12, TokenPriority.NORMAL, true, Instant.now(), UUID.randomUUID());

        assertEquals("A004", acute.getTokenCode());
        assertEquals("P012", pharmacy.getTokenCode());
        assertEquals("H1000", QueueToken.code("H", 1000));
    }

    @Test
    void walkInWaitsForRegistrationUntilAVisitIsLinked() {
        QueueToken token = walkInToken();
        assertTrue(token.isAwaitingRegistration());
        assertEquals("C007", token.getTokenCode());

        UUID visitId = UUID.randomUUID();
        token.linkVisit(visitId);

        assertFalse(token.isAwaitingRegistration());
        assertEquals(visitId, token.getVisitId());
        assertEquals(7, token.getTokenNumber());
        assertEquals(TokenStatus.ISSUED, token.getStatus());
    }

    @Test
    void aRegisteredOrClosedTokenCannotBeLinkedAgain() {
        assertThrows(InvalidTokenTransitionException.class, () -> newToken().linkVisit(UUID.randomUUID()));

        QueueToken cancelled = walkInToken();
        cancelled.cancel(Instant.parse("2026-09-03T09:00:00Z"), "Left", UUID.randomUUID());
        assertThrows(InvalidTokenTransitionException.class, () -> cancelled.linkVisit(UUID.randomUUID()));
    }

    @Test
    void aStreamFilterShowsEveryTicketWithItsLetterIncludingWalkIns() {
        QueueToken walkIn = new QueueToken(null, UUID.randomUUID(), TestStreams.GENERAL, TokenType.STANDARD, 3,
                TokenPriority.NORMAL, true, Instant.now(), UUID.randomUUID());
        QueueToken registered = new QueueToken(UUID.randomUUID(), UUID.randomUUID(), TestStreams.GENERAL,
                TokenType.STANDARD, 4, TokenPriority.NORMAL, true, Instant.now(), UUID.randomUUID());
        QueueToken pharmacy = new QueueToken(UUID.randomUUID(), UUID.randomUUID(), TestStreams.GENERAL,
                TokenType.PHARMACY, 1, TokenPriority.NORMAL, true, Instant.now(), UUID.randomUUID());

        // A003 belongs under Acute even before its holder registers...
        assertTrue(QueueLane.stream("GENERAL").shows(walkIn));
        assertTrue(QueueLane.REGISTRATION.shows(walkIn));
        assertFalse(QueueLane.stream("CHRONIC_CARE").shows(walkIn));
        // ...but they are served from the registration line until then.
        assertEquals(QueueLane.REGISTRATION, QueueLane.of(walkIn));

        assertTrue(QueueLane.stream("GENERAL").shows(registered));
        assertFalse(QueueLane.REGISTRATION.shows(registered));
        assertEquals(QueueLane.stream("GENERAL"), QueueLane.of(registered));

        assertTrue(QueueLane.PHARMACY.shows(pharmacy));
        assertFalse(QueueLane.stream("GENERAL").shows(pharmacy));
    }

    @Test
    void onlyAStandardTokenCanWaitForRegistration() {
        assertThrows(IllegalArgumentException.class, () -> new QueueToken(null, UUID.randomUUID(),
                TestStreams.GENERAL, TokenType.PHARMACY, 1, TokenPriority.NORMAL, true, Instant.now(),
                UUID.randomUUID()));
    }

    @Test
    void callRequiresAWaitingToken() {
        QueueToken token = newToken();
        token.call(Instant.parse("2026-09-03T08:10:00Z"));

        assertThrows(InvalidTokenTransitionException.class,
                () -> token.call(Instant.parse("2026-09-03T08:11:00Z")));
    }

    @Test
    void cancelledTokenCanBeReactivatedAndCancellationDetailsAreCleared() {
        QueueToken token = newToken();
        token.cancel(Instant.parse("2026-09-03T08:10:00Z"), "Patient requested", UUID.randomUUID());

        token.reactivate();

        assertEquals(TokenStatus.ISSUED, token.getStatus());
        assertNull(token.getCancelledAt());
        assertNull(token.getCancelReason());
        assertNull(token.getCancelledByUserId());
    }

    @Test
    void completedTokenCannotBeReactivated() {
        QueueToken token = newToken();
        token.call(Instant.parse("2026-09-03T08:10:00Z"));
        token.complete(Instant.parse("2026-09-03T08:30:00Z"));

        assertThrows(InvalidTokenTransitionException.class, token::reactivate);
    }
}
