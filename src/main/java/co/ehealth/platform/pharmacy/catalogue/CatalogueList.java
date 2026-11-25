package co.ehealth.platform.pharmacy.catalogue;

import java.util.List;

// The dropdown lists behind the product catalogue. Each one is a set of rows
// in pharmacy_catalogue_lookups that pharmacy managers change under
// Product Catalogue -> Sub-lists, so a new bin location or contract never
// needs a release. Adding a list here is all it takes to make it editable;
// attributeFields() adds Tshwane's extra columns to a list.
public enum CatalogueList {
    GENERIC_NAME("Generic names"),
    STRENGTH("Strengths"),
    TRADE_NAME("Trade names"),
    DOSAGE_FORM("Forms"),
    PACK_TYPE("Pack types"),
    ROUTE("Routes (MOA)"),
    ADMINISTRATION_UNIT("Administration units"),
    DIRECTION("Directions"),
    BIN_LOCATION("Bin locations"),
    BIN_CATEGORY("Bin categories"),
    CONTRACT("Contracts"),
    GROUP_1("Group 1"),
    GROUP_2("Group 2"),
    CATEGORY("Categories"),
    EXTENDED_PROPERTY("Extended properties"),
    RESTRICTION("Restrictions"),
    FORMULARY_LEVEL("Formulary levels"),
    EML_STATUS("EML statuses"),
    STORAGE_TEMPERATURE("Storage temperatures");

    public enum AttributeType { TEXT, NUMBER, YES_NO, LIST }

    // One extra column of a list. list names the list a LIST field's value
    // (an item id) comes from.
    public record AttributeField(String key, String label, AttributeType type, CatalogueList list) {
        static AttributeField text(String key, String label) {
            return new AttributeField(key, label, AttributeType.TEXT, null);
        }

        static AttributeField number(String key, String label) {
            return new AttributeField(key, label, AttributeType.NUMBER, null);
        }

        static AttributeField yesNo(String key, String label) {
            return new AttributeField(key, label, AttributeType.YES_NO, null);
        }
    }

    private final String title;

    CatalogueList(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }

    // The columns Tshwane's sub-list screens have beyond code, name and
    // description. A switch rather than constructor arguments, because a
    // list can point at a list declared after it (bin location -> category).
    public List<AttributeField> attributeFields() {
        return switch (this) {
            case GENERIC_NAME -> List.of(AttributeField.text("level", "Level"),
                    AttributeField.text("supplement", "Supplement"));
            case STRENGTH -> List.of(AttributeField.number("strength", "Strength"),
                    AttributeField.number("unitPerStrength", "Unit per strength"),
                    AttributeField.text("units", "Units"));
            case DOSAGE_FORM -> List.of(AttributeField.text("form", "Form"),
                    AttributeField.text("administrationMode", "Administration mode"),
                    AttributeField.text("administrationCode", "Administration code"),
                    AttributeField.yesNo("injectable", "Injectable"));
            case BIN_LOCATION -> List.of(new AttributeField("category", "Bin category", AttributeType.LIST,
                    BIN_CATEGORY), AttributeField.text("binNumber", "Bin no."));
            case ADMINISTRATION_UNIT -> List.of(AttributeField.number("quantity", "Quantity"),
                    AttributeField.text("unit", "Unit"), AttributeField.text("type", "Type"));
            case STORAGE_TEMPERATURE -> List.of(AttributeField.yesNo("coldChain", "Cold chain"));
            default -> List.of();
        };
    }
}
