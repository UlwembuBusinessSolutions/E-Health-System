package co.ehealth.platform.pharmacy.demander;

// The fixed choices of Tshwane's Demander form.
public final class DemanderEnums {

    private DemanderEnums() {
    }

    /** What kind of unit the demander is. A ward has a bed count. */
    public enum UnitType { WARD, CLINIC, ROOM, SUB_PHARMACY }

    public enum Type { REGIONAL_PHARMACY, INTERNAL }

    public enum Authority { LOCAL_AUTHORITY, PROVINCIAL, NATIONAL, PRIVATE }

    public enum RequisitionFrequency { WEEKLY, FORTNIGHTLY, MONTHLY, ON_DEMAND }

    public enum RequisitionDay { MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY }
}
