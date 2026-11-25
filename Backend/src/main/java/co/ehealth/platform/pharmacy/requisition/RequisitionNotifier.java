package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.core.common.AfterCommit;
import co.ehealth.platform.core.notification.PharmacyEmailService;
import co.ehealth.platform.core.notification.PharmacyEmailService.RequisitionMail;
import co.ehealth.platform.core.tenant.Organization;
import co.ehealth.platform.core.tenant.OrganizationRepository;
import co.ehealth.platform.core.tenant.TenantContext;
import co.ehealth.platform.pharmacy.Rands;
import co.ehealth.platform.pharmacy.demander.Demander;
import co.ehealth.platform.pharmacy.PharmacyPeople;
import co.ehealth.platform.pharmacy.PharmacyPeople.Recipient;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

// Who hears about a requisition, and when:
//  - submitted: the clinic's pharmacists (PharmacyPeople) other than the requester;
//  - approved / declined, issued, rest closed: the requester and the demander's head of unit.
// Recipients are worked out and written to the history inside the change's
// transaction; the emails go after it commits (AfterCommit).
@Component
public class RequisitionNotifier {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH);

    private final PharmacyEmailService emails;
    private final PharmacyPeople people;
    private final RequisitionHistory history;
    private final OrganizationRepository organizations;
    private final Clock clock;

    public RequisitionNotifier(PharmacyEmailService emails, PharmacyPeople people, RequisitionHistory history,
                               OrganizationRepository organizations, Clock clock) {
        this.emails = emails;
        this.people = people;
        this.history = history;
        this.organizations = organizations;
        this.clock = clock;
    }

    /** The demander as the emails need it. */
    public record Ward(String name, UUID headUserId) {
        static Ward of(Demander demander) {
            return new Ward(demander.getName(), demander.details().headUserId());
        }
    }

    public void submitted(Requisition r, Ward ward) {
        List<Recipient> approvers = people.pharmacists(r.getFacilityId(), LocalDate.now(clock)).stream()
                .filter(p -> !p.userId().equals(r.getRequestedBy())).toList();
        RequisitionMail mail = mail(r, ward);
        String organisation = organisationName();
        send(r, approvers, "for approval", to -> emails.requisitionToApprove(to.email(), to.firstName(),
                organisation, r.getRequestedByName(), mail, r.getOffScheduleReason()));
    }

    public void approved(Requisition r, Ward ward, Map<UUID, String> productNames) {
        RequisitionMail mail = mail(r, ward);
        String organisation = organisationName();
        List<PharmacyEmailService.ApprovalLine> lines = r.getLines().stream()
                .map(l -> new PharmacyEmailService.ApprovalLine(productNames.get(l.getProductId()),
                        l.getRequestedQuantity(), l.getApprovedQuantity(), l.getApproverNote())).toList();
        send(r, wardPeople(r, ward), "approved", to -> emails.requisitionApproved(to.email(), to.firstName(),
                organisation, r.getDecidedByName(), mail, lines));
    }

    public void declined(Requisition r, Ward ward) {
        RequisitionMail mail = mail(r, ward);
        String organisation = organisationName();
        send(r, wardPeople(r, ward), "declined", to -> emails.requisitionDeclined(to.email(), to.firstName(),
                organisation, r.getDecidedByName(), mail, r.getDeclineReason()));
    }

    public void issued(Requisition r, Ward ward, RequisitionIssue issue, String storeName,
                       Map<UUID, String> productNames) {
        RequisitionMail mail = mail(r, ward);
        String organisation = organisationName();
        Map<UUID, Integer> issuedByLine = issue.getLines().stream().collect(Collectors.groupingBy(
                RequisitionIssueLine::getRequisitionLineId, Collectors.summingInt(RequisitionIssueLine::getQuantity)));
        List<PharmacyEmailService.IssueLine> lines = r.getLines().stream()
                .filter(l -> issuedByLine.containsKey(l.getId()) || l.outstanding() > 0)
                .map(l -> new PharmacyEmailService.IssueLine(productNames.get(l.getProductId()),
                        issuedByLine.getOrDefault(l.getId(), 0), l.outstanding())).toList();
        send(r, wardPeople(r, ward), "issue note " + issue.getNumber(), to -> emails.requisitionIssued(to.email(),
                to.firstName(), organisation, issue.getIssuedByName(), mail, issue.getNumber(), storeName,
                Rands.format(issue.getValue()), lines));
    }

    public void closed(Requisition r, Ward ward, Map<UUID, Integer> closedByLine, Map<UUID, String> productNames) {
        RequisitionMail mail = mail(r, ward);
        String organisation = organisationName();
        List<PharmacyEmailService.ClosedLine> lines = r.getLines().stream()
                .filter(l -> closedByLine.getOrDefault(l.getId(), 0) > 0)
                .map(l -> new PharmacyEmailService.ClosedLine(productNames.get(l.getProductId()),
                        closedByLine.get(l.getId()))).toList();
        send(r, wardPeople(r, ward), "rest closed", to -> emails.requisitionClosed(to.email(), to.firstName(),
                organisation, r.getClosedByName(), mail, r.getCloseReason(), lines));
    }

    private List<Recipient> wardPeople(Requisition r, Ward ward) {
        Map<String, Recipient> byEmail = new LinkedHashMap<>();
        people.person(r.getRequestedBy()).ifPresent(p -> byEmail.put(p.email().toLowerCase(Locale.ROOT), p));
        people.person(ward.headUserId()).ifPresent(p -> byEmail.putIfAbsent(p.email().toLowerCase(Locale.ROOT), p));
        return new ArrayList<>(byEmail.values());
    }

    private void send(Requisition r, List<Recipient> recipients, String what, Consumer<Recipient> sendOne) {
        if (recipients.isEmpty()) {
            return;
        }
        history.record(r.getId(), RequisitionEvent.Kind.EMAILED, null, "Email (" + what + ") to "
                + recipients.stream().map(Recipient::firstName).collect(Collectors.joining(", ")));
        for (Recipient recipient : recipients) {
            AfterCommit.run("requisition " + r.getNumber() + " email to " + recipient.userId(),
                    () -> sendOne.accept(recipient));
        }
    }

    private RequisitionMail mail(Requisition r, Ward ward) {
        return new RequisitionMail(r.getId(), r.getNumber(), ward.name(), r.getPriority().label(),
                r.getRequiredBy().format(DATE), r.getLines().size(), Rands.format(r.value()));
    }

    private String organisationName() {
        return Optional.ofNullable(TenantContext.getCurrentTenant()).flatMap(organizations::findBySchemaName)
                .map(Organization::getDisplayName).orElse("your clinic");
    }
}
