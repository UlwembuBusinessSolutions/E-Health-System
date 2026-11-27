package co.ehealth.platform.visit;

import co.ehealth.platform.core.common.AfterCommit;
import co.ehealth.platform.core.notification.SmsGateway;
import co.ehealth.platform.core.notification.SmsMessageTemplates;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.patient.Patient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

@Service
public class VisitSmsService {
    private final SmsGateway gateway;
    private final VisitRepository visits;
    private final Clock clock;
    private final TransactionTemplate deliveryTransaction;

    public VisitSmsService(SmsGateway gateway, VisitRepository visits, Clock clock, PlatformTransactionManager transactionManager) {
        this.gateway = gateway;
        this.visits = visits;
        this.clock = clock;
        deliveryTransaction = new TransactionTemplate(transactionManager);
        deliveryTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void schedule(Visit visit, Patient patient, Facility facility, QueueToken token) {
        // Recording allocation on an existing visit must not send its number again.
        if (visit.getSmsStatus() != null) return;
        String mobile;
        try {
            mobile = QueueService.normalizeMobileNumber(patient.getContactNumber());
        } catch (InvalidManualTokenException ex) {
            visit.recordSms(null, VisitSmsStatus.INVALID_MOBILE_NUMBER, clock.instant());
            return;
        }
        if (mobile == null) {
            visit.recordSms(null, VisitSmsStatus.NO_MOBILE_NUMBER, clock.instant());
            return;
        }
        String message = SmsMessageTemplates.visit(facility.getName(), visit.getVisitNumber(), token.getTokenCode(),
                visit.getVisitDateTime(), facility.getTimezone());
        visit.recordSms(mobile, VisitSmsStatus.PENDING, null);
        // The request thread retains TenantContext. Snapshot the message before the original transaction closes.
        AfterCommit.run("visit SMS", () -> {
            Outcome outcome = deliveryTransaction.execute(transaction -> {
                Visit persisted = visits.findForSms(visit.getId()).orElseThrow(VisitNotFoundException::new);
                if (persisted.getSmsStatus() == VisitSmsStatus.PENDING) {
                    persisted.recordSms(mobile, send(mobile, message), clock.instant());
                    visits.save(persisted);
                }
                return new Outcome(persisted.getSmsMobileNumber(), persisted.getSmsStatus(), persisted.getSmsAttemptedAt());
            });
            // Update the response entity too; persistence happened in the new transaction above.
            if (outcome != null) visit.recordSms(outcome.mobile(), outcome.status(), outcome.attemptedAt());
        });
    }

    private VisitSmsStatus send(String mobile, String message) {
        try {
            return switch (gateway.send(mobile, message)) {
                case SENT -> VisitSmsStatus.SENT;
                case NOT_CONFIGURED -> VisitSmsStatus.NOT_CONFIGURED;
                case FAILED -> VisitSmsStatus.FAILED;
            };
        } catch (RuntimeException ex) {
            // Visit creation has already committed. Never retry an ambiguous send automatically.
            return VisitSmsStatus.FAILED;
        }
    }

    private record Outcome(String mobile, VisitSmsStatus status, Instant attemptedAt) {}
}
