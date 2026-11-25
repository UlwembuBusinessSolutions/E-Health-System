package co.ehealth.platform.patient;

// patient_dependants.relationship (V65): who the dependant is to the patient.
// The City of Tshwane's list; LEGAL_WARD is someone in the patient's legal
// care (Tshwane's "Legal Guardian"), OTHER needs a description.
public enum DependantRelationship {
    CHILD,
    SPOUSE,
    PARENT,
    SIBLING,
    GRANDCHILD,
    GRANDPARENT,
    NIECE,
    NEPHEW,
    AUNT,
    UNCLE,
    CHILD_IN_LAW,
    PARENT_IN_LAW,
    LEGAL_WARD,
    FRIEND,
    OTHER
}
