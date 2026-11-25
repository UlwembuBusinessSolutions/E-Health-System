package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.core.common.AfterCommit;
import co.ehealth.platform.core.notification.PurchaseOrderEmailService;
import co.ehealth.platform.core.notification.PurchaseOrderEmailService.OrderMail;
import co.ehealth.platform.core.notification.PurchaseOrderEmailService.SupplierLine;
import co.ehealth.platform.core.tenant.Organization;
import co.ehealth.platform.core.tenant.OrganizationRepository;
import co.ehealth.platform.core.tenant.TenantContext;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.PharmacyPeople;
import co.ehealth.platform.pharmacy.PharmacyPeople.Recipient;
import co.ehealth.platform.pharmacy.Rands;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import co.ehealth.platform.pharmacy.supplier.SupplierService;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

// Who hears about a purchase order, and when:
//  - sent for approval: the clinic's registered pharmacists (who may approve), not the person who raised it;
//  - cancelled while waiting for approval: those same pharmacists, less whoever cancelled it;
//  - approved / declined: the person who raised it;
//  - posted with "email the supplier": the supplier's order email.
// Recipients are worked out and written to the history inside the change's
// transaction; the emails go after it commits (AfterCommit).
@Component
class PurchaseOrderNotifier {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH);

    private final PurchaseOrderEmailService emails;
    private final PharmacyPeople people;
    private final PurchaseOrderHistory history;
    private final FacilityRepository facilityRepository;
    private final SupplierService supplierService;
    private final PharmacyProductRepository productRepository;
    private final OrganizationRepository organizations;
    private final Clock clock;

    PurchaseOrderNotifier(PurchaseOrderEmailService emails, PharmacyPeople people, PurchaseOrderHistory history,
                          FacilityRepository facilityRepository, SupplierService supplierService,
                          PharmacyProductRepository productRepository, OrganizationRepository organizations,
                          Clock clock) {
        this.emails = emails;
        this.people = people;
        this.history = history;
        this.facilityRepository = facilityRepository;
        this.supplierService = supplierService;
        this.productRepository = productRepository;
        this.organizations = organizations;
        this.clock = clock;
    }

    void submitted(PurchaseOrder order) {
        OrderMail mail = mail(order);
        String organisation = organisationName();
        send(order, approvers(order, order.getCreatedBy()), "for approval",
                to -> emails.toApprove(to.email(), to.firstName(), organisation, order.getCreatedByName(), mail));
    }

    /** A pending order was cancelled: the approvers who were asked can stop looking at it. */
    void withdrawn(PurchaseOrder order) {
        OrderMail mail = mail(order);
        String organisation = organisationName();
        send(order, approvers(order, order.getCancelledBy()), "cancelled", to -> emails.withdrawn(to.email(),
                to.firstName(), organisation, order.getCancelledByName(), mail, order.getCancelReason()));
    }

    void approved(PurchaseOrder order) {
        OrderMail mail = mail(order);
        String organisation = organisationName();
        send(order, creator(order), "approved",
                to -> emails.approved(to.email(), to.firstName(), organisation, order.getApprovedByName(), mail));
    }

    void declined(PurchaseOrder order) {
        OrderMail mail = mail(order);
        String organisation = organisationName();
        send(order, creator(order), "declined", to -> emails.declined(to.email(), to.firstName(), organisation,
                order.getDeclinedByName(), mail, order.getDeclineReason()));
    }

    void toSupplier(PurchaseOrder order, PharmacySupplier supplier, String emailTo) {
        OrderMail mail = mail(order);
        String organisation = organisationName();
        Map<UUID, PharmacyProduct> products = productRepository
                .findAllById(order.getLines().stream().map(PurchaseOrderLine::getProductId).toList()).stream()
                .collect(Collectors.toMap(PharmacyProduct::getId, Function.identity()));
        List<SupplierLine> lines = order.getLines().stream().filter(line -> line.effectivePacks() > 0)
                .map(line -> new SupplierLine(products.get(line.getProductId()).getDisplayName(),
                        products.get(line.getProductId()).getCode(), line.effectivePacks(),
                        Rands.format(line.getPackCost()), Rands.format(line.value())))
                .toList();
        String contact = Optional.ofNullable(supplier.getContactName()).filter(name -> !name.isBlank())
                .orElse(supplier.getName());
        history.record(order.getId(), PurchaseOrderEvent.Kind.EMAILED, null, "Order emailed to the supplier at " + emailTo);
        AfterCommit.run("purchase order " + order.getNumber() + " email to supplier " + supplier.getId(),
                () -> emails.toSupplier(emailTo, contact, organisation, mail, order.getVoucherNumber(), lines,
                        Rands.format(order.getCharges()), order.getNotes()));
    }

    /** The clinic's registered pharmacists who may decide: never the person who raised it, nor the one acting. */
    private List<Recipient> approvers(PurchaseOrder order, UUID actorId) {
        return people.registeredPharmacists(order.getFacilityId(), LocalDate.now(clock)).stream()
                .filter(p -> !p.userId().equals(order.getCreatedBy()) && !p.userId().equals(actorId))
                .toList();
    }

    private List<Recipient> creator(PurchaseOrder order) {
        return people.person(order.getCreatedBy()).map(List::of).orElse(List.of());
    }

    private void send(PurchaseOrder order, List<Recipient> recipients, String what, Consumer<Recipient> sendOne) {
        if (recipients.isEmpty()) {
            return;
        }
        history.record(order.getId(), PurchaseOrderEvent.Kind.EMAILED, null, "Email (" + what + ") to "
                + recipients.stream().map(Recipient::fullName).collect(Collectors.joining(", ")));
        for (Recipient recipient : recipients) {
            AfterCommit.run("purchase order " + order.getNumber() + " email to " + recipient.userId(),
                    () -> sendOne.accept(recipient));
        }
    }

    private OrderMail mail(PurchaseOrder order) {
        String clinic = facilityRepository.findById(order.getFacilityId()).map(Facility::getName).orElse("your clinic");
        String supplier = supplierService.get(order.getSupplierId()).getName();
        String type = order.getOrderType() == null ? "Not chosen" : order.getOrderType().label();
        String expected = order.getExpectedDelivery() == null ? "Not set" : order.getExpectedDelivery().format(DATE);
        return new OrderMail(order.getId(), order.getNumber(), clinic, supplier, type, order.getLines().size(),
                Rands.format(order.total()), expected);
    }

    private String organisationName() {
        return Optional.ofNullable(TenantContext.getCurrentTenant()).flatMap(organizations::findBySchemaName)
                .map(Organization::getDisplayName).orElse("your clinic");
    }
}
