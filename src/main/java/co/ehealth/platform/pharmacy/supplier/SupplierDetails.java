package co.ehealth.platform.pharmacy.supplier;

import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

// Everything the Add / Edit Supplier screens capture (Tshwane's Supplier
// form): company information, main contact, the three addresses, banking
// and notes. facilityId is the clinic the supplier belongs to.
public record SupplierDetails(
        UUID facilityId,
        String name,
        String shortName,
        String code,
        SupplierType type,
        String contactName,
        String phone,
        String email,
        String fax,
        Address generalAddress,
        Address physicalAddress,
        Address paymentAddress,
        String bankName,
        String bankBranch,
        String bankAccountNumber,
        String bankAccountType,
        boolean ediEnabled,
        String notes) {

    public record Address(String street, String suburb, String city, String postalCode, String country) {

        public static final Address BLANK = new Address(null, null, null, null, null);

        public boolean isBlank() {
            return Stream.of(street, suburb, city, postalCode, country).allMatch(Objects::isNull);
        }

        /** One line, e.g. "12 Main Rd, Arcadia, Pretoria, 0083, South Africa". */
        public String oneLine() {
            return isBlank() ? null : String.join(", ", Stream.of(street, suburb, city, postalCode, country)
                    .filter(Objects::nonNull).toList());
        }
    }

    public Address address(AddressKind kind) {
        Address address = switch (kind) {
            case GENERAL -> generalAddress;
            case PHYSICAL -> physicalAddress;
            case PAYMENT -> paymentAddress;
        };
        return address == null ? Address.BLANK : address;
    }
}
