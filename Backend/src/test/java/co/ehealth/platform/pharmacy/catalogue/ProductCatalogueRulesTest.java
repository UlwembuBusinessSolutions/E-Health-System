package co.ehealth.platform.pharmacy.catalogue;

import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The catalogue's wording rules (description, automatic code, dispensing
// readiness), how lookup ids are checked, and how the master list's
// descriptions give up their generic name.
class ProductCatalogueRulesTest {

    @Test
    void suggestedDescriptionReadsLikeTheMasterList() {
        assertEquals("Abacavir 300mg Tablet; 56 Tablet [PO]",
                ProductDescription.suggest("Abacavir", "300mg", "Tablet", new BigDecimal("56.000"), "Tablet", "PO", false));
        assertEquals("300mg Tablet; 56 Tablet [PO]",
                ProductDescription.suggest("Abacavir", "300mg", "Tablet", new BigDecimal("56"), "Tablet", "PO", true));
        assertEquals("Lidocaine Gel; 3.5 g",
                ProductDescription.suggest("Lidocaine", null, "Gel", new BigDecimal("3.500"), "g", null, false));
        assertNull(ProductDescription.suggest(null, null, null, null, null, "PO", false));
    }

    @Test
    void automaticCodeFollowsTshwane() {
        assertEquals("T-ABAC-0300-0056", ProductDescription.autoCode("Abacavir", "300mg", "Tablet", new BigDecimal("56")));
        // Strength digits are cut to four; a short generic name is padded.
        assertEquals("S-ZN---0201-0240", ProductDescription.autoCode("Zn", "20mg/1mL", "Solution", new BigDecimal("240")));
        assertEquals("C-----------0030", ProductDescription.autoCode(null, null, "Capsule", new BigDecimal("30")));
        assertNull(ProductDescription.autoCode("Abacavir", "300mg", null, new BigDecimal("56")));
    }

    @Test
    void dispensingNeedsGenericStrengthFormPackAndRoute() {
        CatalogueFields blank = CatalogueFields.blank(ProductType.DRUG);
        assertFalse(blank.dispensingReady());
        assertEquals(List.of("Generic name", "Strength", "Form", "Pack size", "Route (MOA)"),
                ProductDescription.missingForDispensing(blank));

        CatalogueFields ready = new CatalogueFields(null, null, null, UUID.randomUUID(), UUID.randomUUID(), null,
                UUID.randomUUID(), Set.of(), false, BigDecimal.TEN, null, null, null, null, null, false, false,
                UUID.randomUUID(), null, null, null, null, null, false, false, false, ProductType.DRUG, null, null,
                null, null, null, null, null, null, null, null, false, false, null, false);
        assertTrue(ready.dispensingReady());
        assertTrue(ProductDescription.missingForDispensing(ready).isEmpty());
    }

    @Test
    void anIdMustComeFromTheFieldsOwnList() {
        CatalogueLookup bin = lookup(CatalogueList.BIN_LOCATION, "ARV");
        CatalogueLookup category = lookup(CatalogueList.CATEGORY, "ARV");
        CatalogueLookups lookups = new CatalogueLookups(List.of(bin, category));

        assertDoesNotThrow(() -> lookups.require(CatalogueList.CATEGORY, category.getId()));
        assertDoesNotThrow(() -> lookups.require(CatalogueList.CATEGORY, null));
        assertThrows(PharmacyValidationException.class, () -> lookups.require(CatalogueList.CATEGORY, bin.getId()));
        assertThrows(PharmacyValidationException.class, () -> lookups.require(CatalogueList.CATEGORY, UUID.randomUUID()));
        assertEquals("ARV", lookups.label(category.getId()));
    }

    @Test
    void genericNameIsTheStartOfTheDescription() {
        assertEquals("Abacavir", MasterListImportService.genericFrom("Abacavir 300mg Tablet; 56 Tablet [PO]", "300mg", "Tablet"));
        assertEquals("Abacavir, Lamivudine",
                MasterListImportService.genericFrom("Abacavir, Lamivudine 120mg/60mg Tablet; 60 Tablet [PO]", "120mg/60mg", "Tablet"));
        // Strength not in the text: cut at the first number.
        assertEquals("Calamine", MasterListImportService.genericFrom("Calamine 100ml Lotion; 100ml Bottle [TOP]", null, "Lotion"));
        assertEquals("Vitamin B12", MasterListImportService.genericFrom("Vitamin B12 1mg/1mL Injection; 1 Ampoule [IM]", "1mg/1mL", "injection"));
        // No number at all: cut before the form.
        assertEquals("Bag, Paper Brown X-LARGE", MasterListImportService.genericFrom("Bag, Paper Brown X-LARGE Bag; 500 Bag [NA]", null, "Bag"));
        // An unclosed bracket left by the cut is dropped.
        assertEquals("Plasma Human", MasterListImportService.genericFrom("Plasma Human (10349 Bioplasma Fdp 200Ml) 200ml LVP; 200ml mL [INJ]", null, "LVP"));
    }

    @Test
    void excelPercentagesBecomePercentagesAgain() {
        assertEquals("25%", MasterListImportService.percentStrength("0.25", "Benzyl Benzoate 25% Emulsion, External; 100ml Bottle [TOP]"));
        assertEquals("0.5%", MasterListImportService.percentStrength("0.005", "Chlorhexidine 0.5% Solution; 500 mL [TOP]"));
        // Only when the description agrees.
        assertEquals("0.25", MasterListImportService.percentStrength("0.25", "Something 0.25mg Tablet"));
        assertEquals("300mg", MasterListImportService.percentStrength("300mg", "Abacavir 300mg Tablet; 56 Tablet [PO]"));
    }

    private static CatalogueLookup lookup(CatalogueList list, String label) {
        CatalogueLookup lookup = new CatalogueLookup(list, null, label, null, java.util.Map.of(), java.time.Instant.now());
        org.springframework.test.util.ReflectionTestUtils.setField(lookup, "id", UUID.randomUUID());
        return lookup;
    }
}
