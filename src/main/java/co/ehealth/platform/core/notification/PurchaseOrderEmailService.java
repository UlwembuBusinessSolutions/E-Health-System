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

// Purchase order emails: one waiting for approval (and its withdrawal), its
// decision, and the order itself to the supplier. Callers send these after their transaction commits.
// Staff emails link to the order; the supplier's carries the full order,
// since a supplier has no login.
@Service
public class PurchaseOrderEmailService {

    private final EmailService emailService;

    public PurchaseOrderEmailService(EmailService emailService) {
        this.emailService = emailService;
    }

    /** The order as every email describes it. Money is already formatted. */
    public record OrderMail(UUID id, String number, String clinic, String supplier, String orderType, int lines,
                            String total, String expectedDelivery) {
    }

    public record SupplierLine(String product, String code, int packs, String packCost, String lineTotal) {
    }

    public void toApprove(String to, String firstName, String organisation, String raisedBy, OrderMail o) {
        String subject = o.number() + " to " + o.supplier() + " needs your approval — " + organisation;
        String text = """
                Hi %s,

                %s sent purchase order %s to %s for approval.

                %s

                Review it at %s
                """.formatted(firstName, raisedBy, o.number(), o.supplier(), plainSummary(o), link(o));
        String html = shell(Accent.BRAND,
                kicker(Accent.BRAND, "A purchase order needs your approval")
                        + greeting("Hi " + esc(firstName) + ",")
                        + lead(esc(raisedBy) + " sent purchase order <strong>" + esc(o.number()) + "</strong> to <strong>"
                        + esc(o.supplier()) + "</strong> for approval.")
                        + infoBox("Order details", summaryRows(o))
                        + ctaButton(Accent.BRAND, link(o), "Review purchase order")
                        + muted("You&rsquo;re getting this because you approve purchase orders at " + esc(o.clinic())
                        + ". The first pharmacist to decide closes it for everyone."),
                footer(FooterAudience.STAFF));
        emailService.send(to, subject, text, html);
    }

    public void approved(String to, String firstName, String organisation, String approverName, OrderMail o) {
        String subject = o.number() + " approved — " + organisation;
        String text = """
                Hi %s,

                %s approved purchase order %s to %s. Post it to the supplier when you're ready.

                %s

                Open it at %s
                """.formatted(firstName, approverName, o.number(), o.supplier(), plainSummary(o), link(o));
        String html = shell(Accent.SUCCESS,
                kicker(Accent.SUCCESS, "Purchase order approved")
                        + greeting("Hi " + esc(firstName) + ",")
                        + lead(esc(approverName) + " approved purchase order <strong>" + esc(o.number())
                        + "</strong> to <strong>" + esc(o.supplier()) + "</strong>. Post it to the supplier when you&rsquo;re ready.")
                        + infoBox("Approved order", summaryRows(o))
                        + ctaButton(Accent.SUCCESS, link(o), "Open purchase order"),
                footer(FooterAudience.STAFF));
        emailService.send(to, subject, text, html);
    }

    public void declined(String to, String firstName, String organisation, String approverName, OrderMail o,
                         String reason) {
        String subject = o.number() + " declined — " + organisation;
        String text = """
                Hi %s,

                %s declined purchase order %s to %s.

                Reason: %s

                Open it at %s
                """.formatted(firstName, approverName, o.number(), o.supplier(), reason, link(o));
        String html = shell(Accent.BRAND,
                kicker(Accent.BRAND, "Purchase order declined")
                        + greeting("Hi " + esc(firstName) + ",")
                        + lead(esc(approverName) + " declined purchase order <strong>" + esc(o.number())
                        + "</strong> to <strong>" + esc(o.supplier()) + "</strong>.")
                        + notice("<strong>Reason:</strong> &ldquo;" + esc(reason) + "&rdquo;")
                        + infoBox("Order details", summaryRows(o))
                        + ctaButton(Accent.BRAND, link(o), "Open purchase order"),
                footer(FooterAudience.STAFF));
        emailService.send(to, subject, text, html);
    }

    /** To the approvers, when an order they were asked to approve is cancelled before anyone decided. */
    public void withdrawn(String to, String firstName, String organisation, String cancelledBy, OrderMail o,
                          String reason) {
        String subject = o.number() + " no longer needs your approval — " + organisation;
        String text = """
                Hi %s,

                %s cancelled purchase order %s to %s, so it no longer needs your approval.
                %s
                Open it at %s
                """.formatted(firstName, cancelledBy, o.number(), o.supplier(),
                reason == null ? "" : "\nReason: " + reason + "\n", link(o));
        String html = shell(Accent.BRAND,
                kicker(Accent.BRAND, "Purchase order cancelled")
                        + greeting("Hi " + esc(firstName) + ",")
                        + lead(esc(cancelledBy) + " cancelled purchase order <strong>" + esc(o.number())
                        + "</strong> to <strong>" + esc(o.supplier()) + "</strong>, so it no longer needs your approval.")
                        + (reason == null ? "" : notice("<strong>Reason:</strong> &ldquo;" + esc(reason) + "&rdquo;"))
                        + infoBox("Order details", summaryRows(o))
                        + ctaButton(Accent.BRAND, link(o), "Open purchase order"),
                footer(FooterAudience.STAFF));
        emailService.send(to, subject, text, html);
    }

    /** The order itself, for the supplier to fulfil. */
    public void toSupplier(String to, String supplierContact, String organisation, OrderMail o, String voucher,
                           List<SupplierLine> lines, String charges, String notes) {
        String subject = "Purchase order " + o.number() + " from " + o.clinic() + " — " + organisation;
        String text = """
                Hello %s,

                Please supply purchase order %s for %s (%s).

                %s
                %s
                Voucher: %s
                Expected delivery: %s
                Charges: %s
                Order total: %s
                %s
                Please quote %s and voucher %s on your invoice and delivery note.
                """.formatted(supplierContact, o.number(), o.clinic(), organisation, o.orderType(),
                lines.stream().map(l -> "  " + l.packs() + " x " + l.product() + " (" + l.code() + ") @ " + l.packCost()
                        + " = " + l.lineTotal()).collect(Collectors.joining("\n")),
                "", voucher, o.expectedDelivery(), charges, o.total(),
                notes == null ? "" : "Notes: " + notes + "\n", o.number(), voucher);
        List<List<String>> rows = new ArrayList<>();
        for (SupplierLine line : lines) {
            rows.add(List.of(esc(line.product()), esc(line.code()), String.valueOf(line.packs()), esc(line.packCost()),
                    esc(line.lineTotal())));
        }
        rows.add(List.of("", "", "", "<strong>Charges</strong>", esc(charges)));
        rows.add(List.of("", "", "", "<strong>Total</strong>", "<strong>" + esc(o.total()) + "</strong>"));
        String html = shell(Accent.BRAND,
                kicker(Accent.BRAND, "Purchase order " + esc(o.number()))
                        + greeting("Hello " + esc(supplierContact) + ",")
                        + lead("Please supply this order for <strong>" + esc(o.clinic()) + "</strong> ("
                        + esc(organisation) + ").")
                        + infoBox("Order", List.of(
                        new InfoRow("Order number", esc(o.number())),
                        new InfoRow("Voucher", esc(voucher)),
                        new InfoRow("Order type", esc(o.orderType())),
                        new InfoRow("Deliver to", esc(o.clinic())),
                        new InfoRow("Expected delivery", esc(o.expectedDelivery()))))
                        + itemsTable(List.of(new ItemsColumn("Product", false), new ItemsColumn("Code", false),
                        new ItemsColumn("Packs", true), new ItemsColumn("Pack cost", true),
                        new ItemsColumn("Line total", true)), rows)
                        + (notes == null ? "" : notice("<strong>Notes:</strong> " + esc(notes)))
                        + muted("Please quote order <strong>" + esc(o.number()) + "</strong> and voucher <strong>"
                        + esc(voucher) + "</strong> on your invoice and delivery note."),
                footer(FooterAudience.SUPPLIER));
        emailService.send(to, subject, text, html);
    }

    private String link(OrderMail o) {
        return emailService.appUrl("/app/pharmacy/purchase-orders/" + o.id());
    }

    private static String plainSummary(OrderMail o) {
        return """
                  Clinic: %s
                  Supplier: %s
                  Order type: %s
                  Lines and total: %d lines, %s
                  Expected delivery: %s""".formatted(o.clinic(), o.supplier(), o.orderType(), o.lines(), o.total(),
                o.expectedDelivery());
    }

    private static List<InfoRow> summaryRows(OrderMail o) {
        return List.of(
                new InfoRow("Purchase order", esc(o.number())),
                new InfoRow("Clinic", esc(o.clinic())),
                new InfoRow("Supplier", esc(o.supplier())),
                new InfoRow("Order type", esc(o.orderType())),
                new InfoRow("Lines and total", o.lines() + (o.lines() == 1 ? " line" : " lines") + " &middot; "
                        + esc(o.total())),
                new InfoRow("Expected delivery", esc(o.expectedDelivery())));
    }
}
