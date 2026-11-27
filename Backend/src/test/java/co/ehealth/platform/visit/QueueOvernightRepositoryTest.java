package co.ehealth.platform.visit;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;

import java.sql.DriverManager;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Real JPQL and PostgreSQL claim-query coverage in a disposable schema.
 * Set QUEUE_TEST_DB_URL (jdbc:postgresql://...), QUEUE_TEST_DB_USER and QUEUE_TEST_DB_PASSWORD to run.
 * Every test rolls back; only this test's randomly named schema is created/dropped.
 */
@EnabledIfEnvironmentVariable(named = "QUEUE_TEST_DB_URL", matches = ".+")
class QueueOvernightRepositoryTest {
    private static final Instant START = Instant.parse("2026-11-25T22:00:00Z");
    private static final Instant END = Instant.parse("2026-11-26T22:00:00Z");
    private static final List<TokenStatus> OPEN = List.of(TokenStatus.ISSUED, TokenStatus.CALLED, TokenStatus.MISSED);
    private static final String SCHEMA = "queue_test_" + UUID.randomUUID().toString().replace("-", "");
    private static SessionFactory factory;
    private Session session;
    private QueueTokenRepository tokens;
    private final UUID facility = UUID.randomUUID();
    private final UUID patient = UUID.randomUUID();

    private static void schemaSql(String sql) throws Exception {
        try (var connection = DriverManager.getConnection(System.getenv("QUEUE_TEST_DB_URL"),
                System.getenv("QUEUE_TEST_DB_USER"), System.getenv("QUEUE_TEST_DB_PASSWORD"));
             var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    @BeforeAll
    static void createSchema() throws Exception {
        schemaSql("CREATE SCHEMA " + SCHEMA);
        String url = System.getenv("QUEUE_TEST_DB_URL");
        factory = new Configuration().addAnnotatedClass(QueueToken.class).addAnnotatedClass(Visit.class)
                .setProperty("hibernate.connection.url", url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA)
                .setProperty("hibernate.connection.username", System.getenv("QUEUE_TEST_DB_USER"))
                .setProperty("hibernate.connection.password", System.getenv("QUEUE_TEST_DB_PASSWORD"))
                .setProperty("hibernate.hbm2ddl.auto", "create")
                .setProperty("hibernate.show_sql", "false")
                .buildSessionFactory();
    }

    @AfterAll
    static void dropSchema() throws Exception {
        if (factory != null) factory.close();
        schemaSql("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @BeforeEach
    void begin() {
        session = factory.openSession();
        session.beginTransaction();
        tokens = new JpaRepositoryFactory(session).getRepository(QueueTokenRepository.class);
    }

    @AfterEach
    void rollback() {
        session.getTransaction().rollback();
        session.close();
    }

    private QueueToken ticket(Instant issued, TokenStatus status, TokenPriority priority, UUID visitId, UUID facilityId) {
        QueueToken token = new QueueToken(visitId, facilityId, TestStreams.GENERAL, TokenType.STANDARD,
                1, priority, true, issued, null);
        if (status == TokenStatus.CALLED || status == TokenStatus.MISSED || status == TokenStatus.COMPLETED)
            token.call(issued.plusSeconds(1));
        if (status == TokenStatus.MISSED) token.markMissed(issued.plusSeconds(2));
        if (status == TokenStatus.COMPLETED) token.complete(issued.plusSeconds(2));
        if (status == TokenStatus.CANCELLED) token.cancel(issued.plusSeconds(2), "Patient left", null);
        session.persist(token);
        session.flush();
        return token;
    }

    @Test
    void liveQueueCarriesOpenStatesOnlyAndHistoryStaysOnItsIssueDate() {
        Instant lastNight = START.minusSeconds(600);
        var waiting = ticket(lastNight, TokenStatus.ISSUED, TokenPriority.NORMAL, null, facility);
        var called = ticket(lastNight, TokenStatus.CALLED, TokenPriority.NORMAL, null, facility);
        var missed = ticket(lastNight, TokenStatus.MISSED, TokenPriority.NORMAL, null, facility);
        var completed = ticket(lastNight, TokenStatus.COMPLETED, TokenPriority.NORMAL, null, facility);
        var cancelled = ticket(lastNight, TokenStatus.CANCELLED, TokenPriority.NORMAL, null, facility);
        var today = ticket(START, TokenStatus.ISSUED, TokenPriority.NORMAL, null, facility);
        ticket(END, TokenStatus.ISSUED, TokenPriority.EMERGENCY, null, facility);
        ticket(lastNight, TokenStatus.ISSUED, TokenPriority.NORMAL, null, UUID.randomUUID());

        assertEquals(List.of(called, waiting, today, missed), tokens.findFacilityQueue(facility, START, END, true));
        assertEquals(List.of(today), tokens.findFacilityQueue(facility, START, END, false));
        var history = tokens.findFacilityQueue(facility, START.minusSeconds(86400), START, false);
        assertEquals(5, history.size());
        assertTrue(history.containsAll(List.of(waiting, called, missed, completed, cancelled)));
    }

    @Test
    void callOrderIncludesOvernightAndStillHonoursPriorityAndLane() {
        var overnight = ticket(START.minusSeconds(600), TokenStatus.ISSUED, TokenPriority.NORMAL, null, facility);
        var today = ticket(START, TokenStatus.ISSUED, TokenPriority.NORMAL, null, facility);
        var emergency = ticket(START.plusSeconds(60), TokenStatus.ISSUED, TokenPriority.EMERGENCY,
                UUID.randomUUID(), facility);
        ticket(START.minusSeconds(300), TokenStatus.COMPLETED, TokenPriority.EMERGENCY, null, facility);

        assertEquals(List.of(emergency, overnight, today), tokens.findCallableQueue(facility, END));
        assertEquals(emergency, tokens.claimNextCallable(facility, END, "GENERAL").orElseThrow());
        assertEquals(overnight, tokens.claimNextCallable(facility, END, "REGISTRATION").orElseThrow());
        overnight.call(START.plusSeconds(300));
        session.flush();
        assertEquals(today, tokens.claimNextCallable(facility, END, "REGISTRATION").orElseThrow());
    }

    @Test
    void patientLookupFindsAnOvernightVisitButIgnoresClosedAndOtherFacilityTickets() {
        Visit visit = new Visit(patient, facility, VisitType.NEW, "GENERAL", START.minusSeconds(600), null);
        visit.assignNumber("VST261125-01");
        session.persist(visit);
        var overnight = ticket(START.minusSeconds(600), TokenStatus.ISSUED, TokenPriority.NORMAL, visit.getId(), facility);
        ticket(START, TokenStatus.COMPLETED, TokenPriority.NORMAL, visit.getId(), facility);
        ticket(START, TokenStatus.CANCELLED, TokenPriority.NORMAL, visit.getId(), facility);
        ticket(START, TokenStatus.ISSUED, TokenPriority.NORMAL, visit.getId(), UUID.randomUUID());

        assertEquals(List.of(overnight), tokens.findPatientOpenTokens(patient, facility, END, OPEN));
        assertTrue(tokens.findPatientOpenTokens(UUID.randomUUID(), facility, END, OPEN).isEmpty());
    }
}
