package co.ehealth.platform.pharmacy.supplier;

// One of a supplier's contact persons, as captured: first name, last name,
// email and phone are required.
public record SupplierContactDetails(String firstName, String lastName, String initials, String position,
                                     String cellPhone, String email, String phone, String fax) {
}
