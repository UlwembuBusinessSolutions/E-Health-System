package co.ehealth.platform.core.notification;

import co.ehealth.platform.core.notification.EmailHtmlTemplate.Accent;
import co.ehealth.platform.core.notification.EmailHtmlTemplate.FooterAudience;
import co.ehealth.platform.core.notification.EmailHtmlTemplate.InfoRow;
import co.ehealth.platform.core.notification.EmailHtmlTemplate.ItemsColumn;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static co.ehealth.platform.core.notification.EmailHtmlTemplate.ctaButton;
import static co.ehealth.platform.core.notification.EmailHtmlTemplate.esc;
import static co.ehealth.platform.core.notification.EmailHtmlTemplate.footer;
import static co.ehealth.platform.core.notification.EmailHtmlTemplate.greeting;
import static co.ehealth.platform.core.notification.EmailHtmlTemplate.infoBox;
import static co.ehealth.platform.core.notification.EmailHtmlTemplate.itemsTable;
import static co.ehealth.platform.core.notification.EmailHtmlTemplate.kicker;
import static co.ehealth.platform.core.notification.EmailHtmlTemplate.lead;
import static co.ehealth.platform.core.notification.EmailHtmlTemplate.muted;
import static co.ehealth.platform.core.notification.EmailHtmlTemplate.notice;
import static co.ehealth.platform.core.notification.EmailHtmlTemplate.shell;

// The pharmacy's stock emails: a requisition to approve, its decision, its
// issue notes and a closed remainder. Callers send these only after their
// transaction commits, so nobody is told about a change that rolled back.
// Each email says what happened and links to the record; nothing clinical.
@Service
public class PharmacyEmailService {

    private final EmailService emailService;

    public PharmacyEmailService(EmailService emailService) {
        this.emailService = emailService;
    }

    /** The requisition as every email describes it. */
    public record RequisitionMail(UUID id, String number, String demander, String priority, String requiredBy,
                                  int items, String value) {
    }

    public record ApprovalLine(String product, long requested, long approved, String note) {
    }

    public record IssueLine(String product, long issued, long stillOwed) {
    }

    public record ClosedLine(String product, long notIssued) {
    }

    public void requisitionToApprove(String to, String firstName, String organisation, String requesterName,
                                     RequisitionMail r, String offScheduleReason) {
        String subject = r.number() + " from " + r.demander() + " needs your approval — " + organisation;
        String text = """
                Hi %s,

                %s sent requisition %s from %s for approval.

                  Priority: %s
                  Required by: %s
                  Items and value: %d items, %s%s

                Review it at %s
                """.formatted(firstName, requesterName, r.number(), r.demander(), r.priority(), r.requiredBy(),
                r.items(), r.value(), offScheduleReason == null ? "" : "\n  Off-schedule reason: " + offScheduleReason,
                link(r));
        String html = shell(Accent.BRAND,
                kicker(Accent.BRAND, "A requisition needs your approval")
                        + greeting("Hi " + esc(firstName) + ",")
                        + lead(esc(requesterName) + " sent requisition <strong>" + esc(r.number())
                        + "</strong> from <strong>" + esc(r.demander()) + "</strong> for approval.")
                        + infoBox("Requisition details", summaryRows(r))
                        + (offScheduleReason == null ? "" : notice("<strong>Sent outside the ward&rsquo;s schedule.</strong> "
                        + "Reason given: &ldquo;" + esc(offScheduleReason) + "&rdquo;"))
                        + ctaButton(Accent.BRAND, link(r), "Review requisition")
                        + muted("You&rsquo;re getting this because you approve requisitions at " + esc(organisation)
                        + ". The first pharmacist to decide closes it for everyone."),
                footer(FooterAudience.STAFF));
        emailService.send(to, subject, text, html);
    }

    public void requisitionApproved(String to, String firstName, String organisation, String approverName,
                                    RequisitionMail r, List<ApprovalLine> lines) {
        String subject = r.number() + " approved — " + organisation;
        String text = """
                Hi %s,

                %s approved requisition %s for %s. The pharmacy will issue it from the store.

                %s

                View it at %s
                """.formatted(firstName, approverName, r.number(), r.demander(), lines.stream()
                .map(l -> "  " + l.product() + ": " + l.approved() + " of " + l.requested()
                        + (l.note() == null ? "" : " (" + l.note() + ")"))
                .collect(Collectors.joining("\n")), link(r));
        List<List<String>> rows = lines.stream().map(l -> List.of(
                esc(l.product()) + (l.note() == null ? "" : "<br><span style=\"font-size:12px;color:#636a62;\">"
                        + esc(l.note()) + "</span>"),
                String.valueOf(l.requested()), String.valueOf(l.approved()))).toList();
        String html = shell(Accent.BRAND,
                kicker(Accent.BRAND, "Your requisition is approved")
                        + greeting("Hi " + esc(firstName) + ",")
                        + lead(esc(approverName) + " approved requisition <strong>" + esc(r.number())
                        + "</strong> for <strong>" + esc(r.demander()) + "</strong>. The pharmacy will issue it from the store.")
                        + itemsTable(List.of(new ItemsColumn("Product", false), new ItemsColumn("Asked", true),
                        new ItemsColumn("Approved", true)), rows)
                        + ctaButton(Accent.BRAND, link(r), "View requisition"),
                footer(FooterAudience.STAFF));
        emailService.send(to, subject, text, html);
    }

    public void requisitionDeclined(String to, String firstName, String organisation, String approverName,
                                    RequisitionMail r, String reason) {
        String subject = r.number() + " declined — " + organisation;
        String text = """
                Hi %s,

                %s declined requisition %s for %s.

                Reason: %s

                View it at %s
                """.formatted(firstName, approverName, r.number(), r.demander(), reason, link(r));
        String html = shell(Accent.BRAND,
                kicker(Accent.BRAND, "Your requisition was declined")
                        + greeting("Hi " + esc(firstName) + ",")
                        + lead(esc(approverName) + " declined requisition <strong>" + esc(r.number())
                        + "</strong> for <strong>" + esc(r.demander()) + "</strong>.")
                        + infoBox("Reason", List.of(new InfoRow("From " + esc(approverName), esc(reason))))
                        + ctaButton(Accent.BRAND, link(r), "View requisition")
                        + muted("If the ward still needs the stock, raise a new requisition."),
                footer(FooterAudience.STAFF));
        emailService.send(to, subject, text, html);
    }

    public void requisitionIssued(String to, String firstName, String organisation, String issuerName,
                                  RequisitionMail r, String issueNumber, String storeName, String issueValue,
                                  List<IssueLine> lines) {
        boolean complete = lines.stream().allMatch(l -> l.stillOwed() == 0);
        String heading = complete ? "Your requisition is issued" : "Your requisition is partly issued";
        String subject = r.number() + (complete ? " issued to " : " partly issued to ") + r.demander() + " — "
                + organisation;
        String text = """
                Hi %s,

                %s issued requisition %s to %s on issue note %s, from %s (%s).%s

                %s

                View it at %s
                """.formatted(firstName, issuerName, r.number(), r.demander(), issueNumber, storeName, issueValue,
                complete ? "" : " The rest stays open and will follow.",
                lines.stream().map(l -> "  " + l.product() + ": issued " + l.issued()
                        + (l.stillOwed() == 0 ? "" : ", still owed " + l.stillOwed())).collect(Collectors.joining("\n")),
                link(r));
        List<List<String>> rows = lines.stream().map(l -> List.of(esc(l.product()), String.valueOf(l.issued()),
                l.stillOwed() == 0 ? "&mdash;" : String.valueOf(l.stillOwed()))).toList();
        String html = shell(Accent.BRAND,
                kicker(Accent.BRAND, heading)
                        + greeting("Hi " + esc(firstName) + ",")
                        + lead(esc(issuerName) + " issued requisition <strong>" + esc(r.number()) + "</strong> to <strong>"
                        + esc(r.demander()) + "</strong> on issue note <strong>" + esc(issueNumber) + "</strong>."
                        + (complete ? "" : " The rest stays open and will follow when stock arrives."))
                        + itemsTable(List.of(new ItemsColumn("Product", false), new ItemsColumn("Issued", true),
                        new ItemsColumn("Still owed", true)), rows)
                        + infoBox("Issue note", List.of(new InfoRow("Number", esc(issueNumber)),
                        new InfoRow("From store &middot; value", esc(storeName) + " &middot; " + esc(issueValue))))
                        + ctaButton(Accent.BRAND, link(r), "View requisition")
                        + muted("Please check the stock against the issue note when it arrives."),
                footer(FooterAudience.STAFF));
        emailService.send(to, subject, text, html);
    }

    public void requisitionClosed(String to, String firstName, String organisation, String closerName,
                                  RequisitionMail r, String reason, List<ClosedLine> lines) {
        String subject = "The rest of " + r.number() + " won't be issued — " + organisation;
        String text = """
                Hi %s,

                %s closed what was still owed on requisition %s for %s. It won't be issued.

                Reason: %s

                %s

                View it at %s
                """.formatted(firstName, closerName, r.number(), r.demander(), reason, lines.stream()
                .map(l -> "  " + l.product() + ": " + l.notIssued()).collect(Collectors.joining("\n")), link(r));
        List<List<String>> rows = new ArrayList<>();
        for (ClosedLine line : lines) {
            rows.add(List.of(esc(line.product()), String.valueOf(line.notIssued())));
        }
        String html = shell(Accent.BRAND,
                kicker(Accent.BRAND, "The rest of your requisition won't be issued")
                        + greeting("Hi " + esc(firstName) + ",")
                        + lead(esc(closerName) + " closed what was still owed on requisition <strong>"
                        + esc(r.number()) + "</strong> for <strong>" + esc(r.demander()) + "</strong>.")
                        + itemsTable(List.of(new ItemsColumn("Product", false), new ItemsColumn("Not issued", true)), rows)
                        + infoBox("Reason", List.of(new InfoRow("From " + esc(closerName), esc(reason))))
                        + ctaButton(Accent.BRAND, link(r), "View requisition")
                        + muted("If the ward still needs these, raise a new requisition."),
                footer(FooterAudience.STAFF));
        emailService.send(to, subject, text, html);
    }

    private String link(RequisitionMail r) {
        return emailService.appUrl("/app/pharmacy/requisitions/" + r.id());
    }

    private static List<InfoRow> summaryRows(RequisitionMail r) {
        return List.of(
                new InfoRow("Requisition", esc(r.number())),
                new InfoRow("Demander", esc(r.demander())),
                new InfoRow("Priority", esc(r.priority())),
                new InfoRow("Required by", esc(r.requiredBy())),
                new InfoRow("Items and value", r.items() + " items &middot; " + esc(r.value())));
    }
}
