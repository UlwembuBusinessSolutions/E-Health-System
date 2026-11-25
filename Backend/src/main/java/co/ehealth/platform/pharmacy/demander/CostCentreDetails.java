package co.ehealth.platform.pharmacy.demander;

import java.math.BigDecimal;

/** A cost centre account as captured: account number (code / vote) and name are required. */
public record CostCentreDetails(String accountNumber, String name, String accountType, String financialYear,
                                BigDecimal annualBudget, String subProgramme, String description) {
}
