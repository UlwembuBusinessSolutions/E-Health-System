package co.ehealth.platform.pharmacy.supplier;

import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;

import java.util.regex.Pattern;

// Tshwane's Add / Edit Supplier rules, in one place: what is required, how
// each field is written, and how long it may be. clean() trims every value,
// turns blanks into nulls and refuses anything that breaks a rule, with the
// message the screen shows.
final class SupplierRules {

    private static final Pattern CODE = Pattern.compile("[A-Za-z0-9]+");
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private SupplierRules() {
    }

    static SupplierDetails clean(SupplierDetails d) {
        if (d.facilityId() == null) {
            throw new PharmacyValidationException("Choose the clinic this supplier belongs to.");
        }
        return new SupplierDetails(
                d.facilityId(),
                required(d.name(), 200, "Enter the supplier name."),
                text(d.shortName(), 30, "short name"),
                code(d.code()),
                d.type(),
                required(d.contactName(), 150, "Enter the main contact's name."),
                phone(d.phone(), "Enter the main contact's phone number."),
                email(d.email(), "Enter the supplier's email address."),
                text(d.fax(), 30, "fax number"),
                address(d.generalAddress(), "general address"),
                address(d.physicalAddress(), "physical address"),
                address(d.paymentAddress(), "payment address"),
                text(d.bankName(), 100, "bank name"),
                text(d.bankBranch(), 20, "branch"),
                digits(text(d.bankAccountNumber(), 30, "account number"), "The account number can only have digits."),
                text(d.bankAccountType(), 50, "account type"),
                d.ediEnabled(),
                text(d.notes(), 2000, "notes"));
    }

    static SupplierContactDetails clean(SupplierContactDetails c) {
        return new SupplierContactDetails(
                required(c.firstName(), 100, "Enter the contact's first name."),
                required(c.lastName(), 100, "Enter the contact's last name."),
                text(c.initials(), 10, "initials"),
                text(c.position(), 100, "position"),
                optionalPhone(c.cellPhone(), "cell phone number"),
                email(c.email(), "Enter the contact's email address."),
                phone(c.phone(), "Enter the contact's phone number."),
                text(c.fax(), 30, "fax number"));
    }

    private static String code(String value) {
        String code = required(value, 30, "Enter a supplier code.");
        if (!CODE.matcher(code).matches()) {
            throw new PharmacyValidationException("The supplier code can only have letters and numbers.");
        }
        return code;
    }

    // Phone numbers are digits only, e.g. 27210001234 (spaces are dropped).
    private static String phone(String value, String missing) {
        String phone = optionalPhone(value, "phone number");
        if (phone == null) {
            throw new PharmacyValidationException(missing);
        }
        return phone;
    }

    private static String optionalPhone(String value, String what) {
        String phone = text(value == null ? null : value.replace(" ", ""), 30, what);
        if (phone != null && !DIGITS.matcher(phone).matches()) {
            throw new PharmacyValidationException("Enter the " + what + " using digits only, e.g. 27210001234.");
        }
        return phone;
    }

    private static String email(String value, String missing) {
        String email = required(value, 200, missing);
        if (!EMAIL.matcher(email).matches()) {
            throw new PharmacyValidationException("\"" + email + "\" is not a valid email address.");
        }
        return email.toLowerCase();
    }

    private static SupplierDetails.Address address(SupplierDetails.Address a, String which) {
        if (a == null) {
            return SupplierDetails.Address.BLANK;
        }
        return new SupplierDetails.Address(
                text(a.street(), 300, which),
                text(a.suburb(), 100, which + " suburb"),
                text(a.city(), 100, which + " city"),
                digits(text(a.postalCode(), 10, which + " postal code"),
                        "The " + which + " postal code can only have digits."),
                text(a.country(), 100, which + " country"));
    }

    private static String digits(String value, String message) {
        if (value != null && !DIGITS.matcher(value).matches()) {
            throw new PharmacyValidationException(message);
        }
        return value;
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
