package co.ehealth.platform.pharmacy.catalogue;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.catalogue.ProductCatalogueService.ProductInput;
import co.ehealth.platform.pharmacy.catalogue.ProductCatalogueService.Source;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Loads the master product list (the "COT-Ulwembu Master Product List"
// sheet) into the catalogue for one clinic. Rows arrive as header -> value
// maps, exactly as the sheet names its columns; the column names are matched
// here, in one place, ignoring case, spaces and punctuation. A product is
// matched on its ICN: new ones are added, known ones are updated with what
// the sheet says and keep everything the sheet does not carry (bin, category,
// flags, a generic name already chosen). Every product ends up on the
// clinic's list unless the clinic had deliberately taken it off. List values
// the sheet uses that a dropdown does not have yet are added to it.
@Service
public class MasterListImportService {

    public static final int MAX_ROWS = 5000;

    private final ProductCatalogueService catalogueService;
    private final CatalogueLookupService lookupService;
    private final PharmacyProductRepository productRepository;
    private final AuditLogService auditLogService;

    public MasterListImportService(ProductCatalogueService catalogueService, CatalogueLookupService lookupService,
                                   PharmacyProductRepository productRepository, AuditLogService auditLogService) {
        this.catalogueService = catalogueService;
        this.lookupService = lookupService;
        this.productRepository = productRepository;
        this.auditLogService = auditLogService;
    }

    // rowNumber is the row in the sheet as the person sees it.
    public record RowProblem(int rowNumber, String icn, String message) {
    }

    public record ImportResult(int created, int updated, int skipped, int listItemsAdded,
                               List<RowProblem> problems) {
    }

    private record ReadyRow(int rowNumber, PharmacyProduct existing, ProductInput input) {
    }

    // rowNumbers, when given, are the sheet's own row numbers for the rows
    // (blank lines and a title above the header are not sent).
    @Transactional
    public ImportResult importRows(UUID facilityId, List<Map<String, String>> sheetRows, List<Integer> rowNumbers,
                                   UUID actorUserId, String actorName) {
        if (facilityId == null) {
            throw new PharmacyValidationException("Choose the clinic to load the product list for.");
        }
        if (sheetRows == null || sheetRows.isEmpty()) {
            throw new PharmacyValidationException("The file has no product rows.");
        }
        if (sheetRows.size() > MAX_ROWS) {
            throw new PharmacyValidationException("A file can hold at most " + MAX_ROWS + " products.");
        }
        boolean numbered = rowNumbers != null && rowNumbers.size() == sheetRows.size();
        List<Map<String, String>> rows = sheetRows.stream().map(MasterListImportService::normalise).toList();
        Map<String, PharmacyProduct> existingByIcn = existingProducts(rows);
        int listItemsBefore = lookupService.all().size();
        Map<String, UUID> lookupIds = new HashMap<>();
        List<RowProblem> problems = new ArrayList<>();
        Set<String> usedIcns = new HashSet<>();
        List<ReadyRow> ready = new ArrayList<>();

        // First pass: check every row completely, and only then make sure the
        // list values it names exist, so a row that is skipped adds nothing
        // and the second pass cannot fail half-way.
        for (int i = 0; i < rows.size(); i++) {
            int rowNumber = numbered && rowNumbers.get(i) != null ? rowNumbers.get(i) : i + 2;
            Map<String, String> row = rows.get(i);
            String icn = text(row, "icn", 50);
            String description = text(row, "idescription", "description", 200);
            if (icn == null && description == null) {
                continue; // an empty line
            }
            if (icn == null || description == null) {
                problems.add(new RowProblem(rowNumber, icn, icn == null ? "The ICN is missing."
                        : "The description is missing."));
                continue;
            }
            String key = icn.toUpperCase(Locale.ROOT);
            if (usedIcns.contains(key)) {
                problems.add(new RowProblem(rowNumber, icn,
                        "This ICN is on an earlier row of the file, which was used instead."));
                continue;
            }
            try {
                PharmacyProduct existing = existingByIcn.get(key);
                StockProfileFields baseProfile = baseProfile(existing, facilityId);
                StockProfileFields profile = mergeProfile(row, baseProfile);
                checkScalars(row);
                CatalogueFields base = existing == null ? CatalogueFields.blank(ProductType.DRUG)
                        : catalogueService.fieldsOf(existing);
                ProductCatalogueService.requireStorable(numbersOf(row, base), profile);
                CatalogueFields fields = merge(row, base, description, lookupIds);
                String barcode = text(row, "barcodeforunitpack", "barcode", 64);
                ready.add(new ReadyRow(rowNumber, existing, new ProductInput(icn, description,
                        barcode != null ? barcode : existing == null ? null : existing.getBarcode(), null,
                        existing == null || existing.isActive(), fields, facilityId, profile, null)));
                usedIcns.add(key);
            } catch (PharmacyValidationException | ArithmeticException | IllegalArgumentException ex) {
                // NumberFormatException (an IllegalArgumentException) and a
                // fraction where a whole number belongs both mean a bad number.
                problems.add(new RowProblem(rowNumber, icn, ex instanceof PharmacyValidationException
                        ? ex.getMessage() : "A number in this row could not be read."));
            }
        }

        CatalogueLookups lookups = lookupService.lookups();
        int created = 0;
        int updated = 0;
        for (ReadyRow row : ready) {
            try {
                if (row.existing() == null) {
                    catalogueService.create(row.input(), lookups, actorUserId, actorName, Source.IMPORT);
                    created++;
                } else {
                    catalogueService.update(row.existing(), row.input(), lookups, actorUserId, actorName,
                            Source.IMPORT);
                    updated++;
                }
            } catch (PharmacyValidationException ex) {
                // Every row was checked above, so this is unexpected; a
                // half-loaded sheet is worse than none, so undo it all.
                throw new PharmacyValidationException("Row " + row.rowNumber() + " (" + row.input().icn() + "): "
                        + ex.getMessage() + " Nothing was imported.");
            }
        }
        int listItemsAdded = lookupService.all().size() - listItemsBefore;
        // One entry for the whole sheet, filed against the clinic it was
        // loaded for; each product also has its own added/updated entry.
        auditLogService.append(actorUserId, facilityId, "PRODUCT_MASTER_LIST_IMPORTED", "Facility",
                facilityId.toString(), null, AuditDetails.of("rows", sheetRows.size(), "productsAdded", created,
                        "productsUpdated", updated, "rowsSkipped", problems.size(), "listItemsAdded",
                        listItemsAdded));
        return new ImportResult(created, updated, problems.size(), listItemsAdded, problems);
    }

    // One query for every ICN in the sheet rather than one per row.
    private Map<String, PharmacyProduct> existingProducts(List<Map<String, String>> rows) {
        Set<String> icns = rows.stream().map(row -> text(row, "icn", 50)).filter(icn -> icn != null)
                .map(icn -> icn.toUpperCase(Locale.ROOT)).collect(Collectors.toSet());
        if (icns.isEmpty()) {
            return Map.of();
        }
        return productRepository.findByCodeNormalizedIn(icns).stream()
                .collect(Collectors.toMap(p -> p.getCode().trim().toUpperCase(Locale.ROOT), Function.identity(),
                        (a, b) -> a));
    }

    // The clinic's current profile; a product the clinic has never had is
    // put on its list, and one the clinic took off stays off.
    private StockProfileFields baseProfile(PharmacyProduct existing, UUID facilityId) {
        if (existing == null) {
            return StockProfileFields.notStocked().stocking(true, null, null, null);
        }
        StockProfileFields current = catalogueService.currentProfile(existing.getId(), facilityId);
        return catalogueService.clinicKnowsProduct(existing.getId(), facilityId) ? current
                : current.stocking(true, null, null, null);
    }

    // The sheet's values over the product's current ones: a blank cell keeps
    // what is on file.
    private CatalogueFields merge(Map<String, String> row, CatalogueFields b, String description,
                                  Map<String, UUID> ids) {
        String strength = percentStrength(text(row, "strength", 200), description);
        String form = text(row, "dosageform", "form", 200);
        // The sheet has no generic-name column, so the name is read from the
        // description, but only for a product that has none yet: a name a
        // pharmacist chose is never replaced by the guess.
        String explicitGeneric = text(row, "genericname", 200);
        UUID genericId = explicitGeneric != null ? id(ids, CatalogueList.GENERIC_NAME, explicitGeneric)
                : b.genericNameId() != null ? b.genericNameId()
                : id(ids, CatalogueList.GENERIC_NAME, genericFrom(description, strength, form));
        return new CatalogueFields(
                or(text(row, "ecn", 40), b.ecn()), or(text(row, "nsn", 40), b.nsn()), b.financialCode(),
                genericId,
                or(id(ids, CatalogueList.STRENGTH, strength), b.strengthId()),
                or(id(ids, CatalogueList.TRADE_NAME, text(row, "brandname", "tradename", 200)), b.tradeNameId()),
                or(id(ids, CatalogueList.DOSAGE_FORM, form), b.dosageFormId()),
                b.extendedPropertyIds(), b.excludeGenericInDescription(),
                or(decimal(row, "packsize", 3), b.packSize()),
                or(id(ids, CatalogueList.PACK_TYPE, text(row, "packsizeunit", "packtype", 200)), b.packTypeId()),
                or(integer(row, "moq"), b.moq()), or(decimal(row, "price", 2), b.packCost()), b.markupPercent(),
                or(id(ids, CatalogueList.CONTRACT, text(row, "contract", 200)), b.contractId()),
                b.vatExempt(), b.breakPack(),
                or(id(ids, CatalogueList.ROUTE, text(row, "routemodeofadministration", "route", 200)), b.routeId()),
                or(id(ids, CatalogueList.DIRECTION, text(row, "direction", 200)), b.directionId()),
                or(id(ids, CatalogueList.ADMINISTRATION_UNIT, text(row, "unit", 200)), b.administrationUnitId()),
                or(schedule(row), b.schedule()), b.storageTemperatureId(), b.storageConditions(),
                b.injectable(), b.paediatric(), b.pregnancy(),
                or(productType(text(row, "producttype", 40)), b.productType()),
                or(orderType(text(row, "ordertype", 40)), b.orderType()),
                or(text(row, "atc", 20), b.atcCode()),
                or(id(ids, CatalogueList.GROUP_1, text(row, "group1", 200)), b.group1Id()),
                or(id(ids, CatalogueList.GROUP_2, text(row, "group2", 200)), b.group2Id()),
                b.categoryId(), b.restrictionId(), b.formularyLevelId(),
                or(id(ids, CatalogueList.EML_STATUS, emlStatus(text(row, "emlstatus", 40))), b.emlStatusId()),
                or(ven(text(row, "ven", 10)), b.ven()), b.abc(),
                text(row, "institution", 10) != null ? truthy(text(row, "institution", 10)) : b.institution(),
                b.institutionFormulary(), b.reorderStatus(), b.noReorderAlerts());
    }

    // The row's numbers alone, for the size checks before any list is touched.
    private static CatalogueFields numbersOf(Map<String, String> row, CatalogueFields b) {
        return new CatalogueFields(null, null, null, null, null, null, null, Set.of(), false,
                or(decimal(row, "packsize", 3), b.packSize()), null, null, or(decimal(row, "price", 2), b.packCost()),
                b.markupPercent(), null, false, false, null, null, null, null, null, null, false, false, false,
                ProductType.DRUG, null, null, null, null, null, null, null, null, null, null, false, false, null, false);
    }

    // Reads every typed value of the row once, so a bad one skips the row
    // before any of its list values are added.
    private static void checkScalars(Map<String, String> row) {
        decimal(row, "packsize", 3);
        decimal(row, "price", 2);
        integer(row, "moq");
        schedule(row);
        productType(text(row, "producttype", 40));
        orderType(text(row, "ordertype", 40));
        ven(text(row, "ven", 10));
    }

    private static StockProfileFields mergeProfile(Map<String, String> row, StockProfileFields b) {
        return new StockProfileFields(b.stocked(), b.binLocationId(), or(integer(row, "min"), b.minimum()),
                or(integer(row, "max"), b.maximum()), or(integer(row, "safetystock"), b.safetyStock()),
                or(integer(row, "leadtime"), b.leadTimeDays()), b.reviewPeriodDays(), b.reorderPoint(),
                b.safetyFactor(), b.orderCycleDays(), b.autoReturn(), b.avgMonthlyConsumption(), b.stdDeviation(),
                b.serviceLevelZ());
    }

    // Excel keeps a strength typed as "25%" as 0.25. The description still
    // says 25%, so the percentage is put back when the description agrees.
    static String percentStrength(String strength, String description) {
        if (strength == null || !strength.matches("0?\\.\\d+") || !description.contains("%")) {
            return strength;
        }
        String percent = new BigDecimal(strength).movePointRight(2).stripTrailingZeros().toPlainString() + "%";
        return description.contains(percent) ? percent : strength;
    }

    // The description starts with the generic name: "Abacavir, Lamivudine
    // 120mg/60mg Tablet; 60 Tablet [PO]". It ends where the strength starts,
    // else at the first number, else before the form; trailing punctuation
    // and an unclosed bracket are dropped.
    static String genericFrom(String description, String strength, String form) {
        String head = description.split(";")[0];
        String lower = head.toLowerCase(Locale.ROOT);
        int cut = strength == null ? -1 : lower.indexOf(strength.toLowerCase(Locale.ROOT));
        for (int i = 1; cut <= 0 && i < head.length(); i++) {
            if (Character.isDigit(head.charAt(i))) {
                cut = i;
            }
        }
        if (cut <= 0 && form != null) {
            cut = lower.indexOf(" " + form.toLowerCase(Locale.ROOT));
        }
        String generic = (cut > 0 ? head.substring(0, cut) : head).trim();
        int open = generic.lastIndexOf('(');
        if (open >= 0 && generic.indexOf(')', open) < 0) {
            generic = generic.substring(0, open);
        }
        generic = generic.replaceAll("[\\s,;/(-]+$", "").trim();
        return generic.isEmpty() ? null : generic;
    }

    private UUID id(Map<String, UUID> ids, CatalogueList list, String label) {
        if (label == null) {
            return null;
        }
        return ids.computeIfAbsent(list + "|" + label.toLowerCase(Locale.ROOT),
                key -> lookupService.findOrAdd(list, label).getId());
    }

    // Header names as the sheet writes them ("Route/Mode of administration",
    // "Strength ") become plain keys ("routemodeofadministration", "strength").
    private static Map<String, String> normalise(Map<String, String> row) {
        Map<String, String> clean = new HashMap<>();
        if (row != null) {
            row.forEach((header, value) -> {
                if (header != null) {
                    clean.putIfAbsent(header.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""), value);
                }
            });
        }
        return clean;
    }

    private static String text(Map<String, String> row, String key, int max) {
        String value = row.get(key);
        if (value == null) {
            return null;
        }
        String trimmed = value.trim().replaceAll("\\s+", " ");
        // Spreadsheet placeholders for "nothing here". NA is a real route.
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (trimmed.isEmpty() || upper.equals("NULL") || upper.equals("#N/A") || upper.equals("N/A")
                || upper.equals("NA") && !key.startsWith("route")) {
            return null;
        }
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }

    private static String text(Map<String, String> row, String key, String otherKey, int max) {
        return or(text(row, key, max), text(row, otherKey, max));
    }

    private static BigDecimal decimal(Map<String, String> row, String key, int scale) {
        String value = text(row, key, 30);
        if (value == null) {
            return null;
        }
        BigDecimal number = new BigDecimal(value.replace("R", "").replace(",", "").replace(" ", "").trim());
        if (number.signum() < 0) {
            throw new PharmacyValidationException("\"" + value + "\" cannot be negative.");
        }
        return number.signum() == 0 && scale == 3 ? null : number.setScale(scale, RoundingMode.HALF_UP);
    }

    private static Integer integer(Map<String, String> row, String key) {
        String value = text(row, key, 30);
        if (value == null) {
            return null;
        }
        BigDecimal number = new BigDecimal(value.replace(",", "").replace(" ", "").trim());
        if (number.signum() < 0 || number.stripTrailingZeros().scale() > 0) {
            throw new PharmacyValidationException("\"" + value + "\" must be a whole number, 0 or more.");
        }
        return number.intValueExact();
    }

    // "5", "S5", "S 5", "Schedule 5".
    private static Integer schedule(Map<String, String> row) {
        String value = text(row, "schedule", 20);
        if (value == null) {
            return null;
        }
        String digits = value.replaceAll("[^0-9]", "");
        int schedule = digits.isEmpty() ? -1 : Integer.parseInt(digits);
        if (schedule < 0 || schedule > 8) {
            throw new PharmacyValidationException("\"" + value + "\" is not a schedule from 0 to 8.");
        }
        return schedule;
    }

    private static ProductType productType(String value) {
        if (value == null) {
            return null;
        }
        String lower = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (lower.startsWith("drug") || lower.startsWith("medicine")) {
            return ProductType.DRUG;
        }
        if (lower.equals("m") || lower.startsWith("medsup") || lower.startsWith("medicalsup")
                || lower.startsWith("surgical") || lower.startsWith("supply") || lower.startsWith("consumable")) {
            return ProductType.MEDICAL_SUPPLY;
        }
        return ProductType.OTHER;
    }

    private static OrderType orderType(String value) {
        if (value == null) {
            return null;
        }
        return switch (value.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "")) {
            case "depot", "regionaldepot" -> OrderType.DEPOT;
            case "ddv" -> OrderType.DDV;
            case "buyout" -> OrderType.BUY_OUT;
            case "internal" -> OrderType.INTERNAL;
            default -> throw new PharmacyValidationException("\"" + value + "\" is not an order type."
                    + " Use Depot, DDV, Buy Out or Internal.");
        };
    }

    private static VenClass ven(String value) {
        if (value == null) {
            return null;
        }
        return switch (value.toUpperCase(Locale.ROOT).substring(0, 1)) {
            case "V" -> VenClass.V;
            case "E" -> VenClass.E;
            case "N" -> VenClass.N;
            default -> throw new PharmacyValidationException("\"" + value + "\" is not a VEN value. Use V, E or N.");
        };
    }

    // The sheet says EML / NON-EML; the catalogue's list says Yes / No.
    private static String emlStatus(String value) {
        if (value == null) {
            return null;
        }
        return value.equalsIgnoreCase("EML") ? "Yes" : value.equalsIgnoreCase("NON-EML") ? "No" : value;
    }

    private static boolean truthy(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.equals("true") || lower.equals("1") || lower.equals("yes") || lower.equals("y");
    }

    private static <T> T or(T value, T fallback) {
        return value == null ? fallback : value;
    }
}
