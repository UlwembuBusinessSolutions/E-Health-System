package co.ehealth.platform.pharmacy.catalogue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// The wording rules of the catalogue, kept free of the database so they can
// be tested on their own. The editor works the same rules out live in the
// browser (catalogueRules.ts); these are what the server stands by.
public final class ProductDescription {

    private ProductDescription() {
    }

    // The suggested description, written the way the master product list
    // writes them: "Abacavir 300mg Tablet; 56 Tablet [PO]". Missing parts are
    // left out; null when nothing is known yet.
    public static String suggest(String generic, String strength, String form, BigDecimal packSize,
                                 String packType, String route, boolean excludeGeneric) {
        String item = join(" ", excludeGeneric ? null : generic, strength, form);
        String pack = join(" ", plain(packSize), packType);
        String text = join("; ", item, pack);
        if (text == null) {
            return null;
        }
        return isBlank(route) ? text : text + " [" + route.trim() + "]";
    }

    // Tshwane's automatic code, F-GENE-STRN-PACK: the form's initial, the
    // first four letters of the generic name, and four digits each from the
    // strength and the pack size. Null until the form is known, as there.
    public static String autoCode(String generic, String strength, String form, BigDecimal packSize) {
        if (isBlank(form)) {
            return null;
        }
        String genericPart = isBlank(generic) ? "----"
                : padRight(first(generic.trim().toUpperCase(Locale.ROOT), 4), '-');
        return form.trim().substring(0, 1).toUpperCase(Locale.ROOT) + "-" + genericPart + "-" + digits(strength)
                + "-" + digits(plain(packSize));
    }

    // What still has to be filled in before the product counts as ready to
    // dispense, in words; empty when it is ready.
    public static List<String> missingForDispensing(CatalogueFields fields) {
        List<String> missing = new ArrayList<>();
        if (fields.genericNameId() == null) {
            missing.add("Generic name");
        }
        if (fields.strengthId() == null) {
            missing.add("Strength");
        }
        if (fields.dosageFormId() == null) {
            missing.add("Form");
        }
        if (fields.packSize() == null) {
            missing.add("Pack size");
        }
        if (fields.routeId() == null) {
            missing.add("Route (MOA)");
        }
        return missing;
    }

    // 56.000 -> "56", 3.500 -> "3.5".
    public static String plain(BigDecimal number) {
        return number == null ? null : number.stripTrailingZeros().toPlainString();
    }

    private static String digits(String text) {
        if (isBlank(text)) {
            return "----";
        }
        String onlyDigits = first(text.replaceAll("[^0-9]", ""), 4);
        return "0".repeat(4 - onlyDigits.length()) + onlyDigits;
    }

    private static String first(String text, int length) {
        return text.length() <= length ? text : text.substring(0, length);
    }

    private static String padRight(String text, char pad) {
        return text + String.valueOf(pad).repeat(4 - text.length());
    }

    private static String join(String separator, String... parts) {
        List<String> present = new ArrayList<>();
        for (String part : parts) {
            if (!isBlank(part)) {
                present.add(part.trim());
            }
        }
        return present.isEmpty() ? null : String.join(separator, present);
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
