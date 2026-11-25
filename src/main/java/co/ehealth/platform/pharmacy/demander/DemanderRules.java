package co.ehealth.platform.pharmacy.demander;

import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionDay;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionFrequency;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.UnitType;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

// Tshwane's Add / Edit Demander rules in one place: clinic, name and store
// are required; phone 10–11 digits, fax up to 11 digits and email checked
// only when given; counts are whole numbers; a bed count only for wards;
// IP ranges as an address or CIDR. clean() trims every value and refuses
// anything that breaks a rule, with the message the screen shows.
final class DemanderRules {

    static final int MAX_IP_RANGES = 20;
    private static final int MAX_COUNT = 10_000_000;
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final Pattern IPV4 = Pattern.compile(
            "((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])\\.){3}(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])(/([0-9]|[12][0-9]|3[0-2]))?");
    private static final BigDecimal MAX_VALUE = new BigDecimal("999999999999.99");

    private DemanderRules() {
    }

    static DemanderDetails clean(DemanderDetails d) {
        if (d.facilityId() == null) {
            throw new PharmacyValidationException("Please select a clinic.");
        }
        if (d.storeLocationId() == null) {
            throw new PharmacyValidationException("Please select a store.");
        }
        UnitType unitType = d.unitType() == null ? UnitType.WARD : d.unitType();
        if (d.level() != null && (d.level() < 1 || d.level() > 4)) {
            throw new PharmacyValidationException("The level is 1 to 4.");
        }
        BigDecimal maxValue = d.maxRequisitionValue() == null ? BigDecimal.ZERO : d.maxRequisitionValue();
        if (maxValue.signum() < 0 || maxValue.compareTo(MAX_VALUE) > 0 || maxValue.scale() > 2) {
            throw new PharmacyValidationException("Enter the max requisition value in rand, e.g. 50000 (0 = no limit).");
        }
        return new DemanderDetails(
                d.facilityId(),
                unitType,
                required(d.name(), 200, "Demander name is required."),
                text(d.description(), 300, "description"),
                d.type(),
                text(d.accountNumber(), 50, "account number"),
                d.authority(),
                d.level(),
                d.storeLocationId(),
                unitType == UnitType.WARD ? count(d.bedCount(), "bed count") : null,
                d.dispensing(),
                d.useMax(),
                text(d.contactName(), 150, "contact name"),
                phone(d.phone()),
                fax(d.fax()),
                email(d.email()),
                count(d.serviceBeds(), "beds"),
                count(d.inPatients(), "in-patients"),
                count(d.outPatients(), "out-patients"),
                count(d.population(), "estimated population"),
                count(d.pp(), "PP"),
                count(d.lt(), "LT"),
                d.costCentreId(),
                d.headUserId(),
                ipRanges(d.ipRanges()),
                d.restrictItems(),
                d.allowUrgent(),
                d.requireAuthorisation(),
                d.transfersBetween(),
                d.roomStock(),
                d.requisitionFrequency() == null ? RequisitionFrequency.FORTNIGHTLY : d.requisitionFrequency(),
                d.requisitionDay() == null ? RequisitionDay.TUESDAY : d.requisitionDay(),
                maxValue.setScale(2),
                text(d.notes(), 2000, "notes"));
    }

    // Tshwane: optional, but 10 or 11 digits when given.
    private static String phone(String value) {
        String phone = text(value == null ? null : value.replace(" ", ""), 20, "phone number");
        if (phone != null && (!DIGITS.matcher(phone).matches() || phone.length() < 10 || phone.length() > 11)) {
            throw new PharmacyValidationException("Enter a valid 10-digit phone number.");
        }
        return phone;
    }

    private static String fax(String value) {
        String fax = text(value == null ? null : value.replace(" ", ""), 20, "fax number");
        if (fax != null && (!DIGITS.matcher(fax).matches() || fax.length() > 11)) {
            throw new PharmacyValidationException("Enter the fax number using up to 11 digits.");
        }
        return fax;
    }

    private static String email(String value) {
        String email = text(value, 200, "email");
        if (email != null && !EMAIL.matcher(email).matches()) {
            throw new PharmacyValidationException("Enter a valid email address.");
        }
        return email == null ? null : email.toLowerCase();
    }

    private static Integer count(Integer value, String what) {
        if (value != null && (value < 0 || value > MAX_COUNT)) {
            throw new PharmacyValidationException("The " + what + " must be a whole number from 0.");
        }
        return value;
    }

    static List<String> ipRanges(List<String> values) {
        List<String> ranges = new ArrayList<>();
        if (values == null) {
            return ranges;
        }
        for (String value : values) {
            String range = text(value, 43, "IP range");
            if (range == null || ranges.contains(range)) {
                continue;
            }
            if (!IPV4.matcher(range).matches()) {
                throw new PharmacyValidationException("\"" + range
                        + "\" is not an IP address or range. Use e.g. 192.168.1.20 or 192.168.1.0/24.");
            }
            ranges.add(range);
        }
        if (ranges.size() > MAX_IP_RANGES) {
            throw new PharmacyValidationException("A demander can have at most " + MAX_IP_RANGES + " IP ranges.");
        }
        // Kept sorted, the order they are stored in, so saving the same
        // ranges in another order is no change.
        ranges.sort(null);
        return ranges;
    }

    private static String required(String value, int max, String missing) {
        String text = text(value, max, null);
        if (text == null) {
            throw new PharmacyValidationException(missing);
        }
        return text;
    }

    static String text(String value, int max, String what) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim().replaceAll("[ \\t]+", " ");
        if (trimmed.length() > max) {
            throw new PharmacyValidationException(
                    (what == null ? "This field" : "The " + what) + " can be at most " + max + " characters.");
        }
        return trimmed;
    }
}
