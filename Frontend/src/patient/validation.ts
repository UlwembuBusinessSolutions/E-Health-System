import { z } from "zod";

// Mirrors PatientController.RegisterPatientRequest field-for-field. Only
// format is checked client-side (13 digits) — the real check-digit/date
// validation (SouthAfricanIdNumber.parse()) is server-side, same "client
// checks shape, server checks the actual business rule" split
// staff/validation.ts's own idNumber field already uses.
export const registerPatientSchema = z.object({
  firstName: z.string().trim().min(1, "First name is required").max(100),
  lastName: z.string().trim().min(1, "Last name is required").max(100),
  // Tshwane's "Nationality". A South African gives the SA ID number (checked
  // below); a Non-South African or Non-Documented patient gives their date of
  // birth and sex instead, and a Non-South African a passport and/or asylum or
  // refugee permit number.
  nationality: z.enum(["SOUTH_AFRICAN", "NON_SOUTH_AFRICAN", "NON_DOCUMENTED"]),
  idNumber: z.string().trim(),
  dateOfBirth: z.string(),
  gender: z.string(),
  // Gender, asked of every patient (documented or not); starts from the sex.
  genderIdentity: z.string().min(1, "Choose the patient's gender"),
  asylumNumber: z.string().trim().max(30),
  address: z.string().trim().min(1, "Address is required").max(500),
  contactNumber: z
    .string()
    .trim()
    .regex(/^\+?[0-9]{9,15}$/, "Enter a valid contact number, e.g. +27821234567"),
  // Optional — cross-tenant patient migration's own notification email is
  // the first thing that actually reads this; an empty string is valid
  // (RegisterPatientPayload's own optional field), a non-empty one must
  // still look like an email.
  email: z.string().trim().email("Enter a valid email address").optional().or(z.literal("")),
  // "Does the patient have any dependants?" The rows are only checked (and
  // sent) when the answer is yes.
  hasDependants: z.enum(["", "YES", "NO"]),
  dependants: z.array(
    z.object({
      firstName: z.string().trim().max(100),
      lastName: z.string().trim().max(100),
      idNumber: z.string().trim(),
      age: z.string().trim(),
      relationship: z.string(),
      relationshipOther: z.string().trim().max(60),
      dependantCode: z.string().trim(),
    }),
  ),
  // "Does the patient have medical aid?" The provider and number are only
  // asked (and sent) when the answer is yes.
  hasMedicalAid: z.enum(["", "YES", "NO"]),
  medicalAidProvider: z.string().trim().max(100),
  medicalAidNumber: z.string().trim().max(50),
  // Supplementary to idNumber above, not an alternative to it — see
  // PatientController.RegisterPatientRequest's own why-note. No format
  // check beyond length: passport number formats vary too widely across
  // issuing countries for one regex the way idNumber's SA-specific pattern
  // works.
  passportNumber: z.string().trim().max(20),
  passportExpiry: z.string().trim(),
  // Patient Registration -> Add New Patient extras (V62). All optional.
  fileNumber: z
    .string()
    .trim()
    .regex(/^([A-Za-z0-9/-]{1,20})?$/, "Up to 20 letters, digits, / or -, e.g. 10234 or KP/10234"),
  title: z.string(),
  maritalStatus: z.string(),
  homeLanguage: z.string(),
  religion: z.string(),
  populationGroup: z.string(),
  // Required for a permanent resident (their SA ID number says they are not a
  // citizen); an SA citizen's is South Africa, set from the ID number.
  citizenshipCountry: z.string().trim().max(60),
  alternativeContactNumber: z
    .string()
    .trim()
    .regex(/^(\+?[0-9]{9,15})?$/, "Enter a valid number, e.g. 0821234567"),
  suburb: z.string().trim().max(100),
  city: z.string().trim().max(100),
  province: z.string(),
  postalCode: z
    .string()
    .trim()
    .regex(/^([0-9]{4})?$/, "A South African postal code has 4 digits"),
  ward: z.string().trim().max(20),
  employmentStatus: z.string(),
  employerName: z.string().trim().max(150),
  occupation: z.string().trim().max(100),
  workContactNumber: z
    .string()
    .trim()
    .regex(/^(\+?[0-9]{9,15})?$/, "Enter a valid number, e.g. 0121234567"),
  workAddress: z.string().trim().max(300),
  employerEmail: z.string().trim().email("Enter a valid email address").max(150).optional().or(z.literal("")),
  // The workplace address: country (ISO code), province, city, suburb and area code.
  employerCountry: z.string(),
  employerProvince: z.string().trim().max(60),
  employerCity: z.string().trim().max(100),
  employerSuburb: z.string().trim().max(100),
  employerPostalCode: z.string().trim().max(10),
  nokFirstName: z.string().trim().max(100),
  nokLastName: z.string().trim().max(100),
  nokRelationship: z.string(),
  nokContactNumber: z
    .string()
    .trim()
    .regex(/^(\+?[0-9]{9,15})?$/, "Enter a valid contact number, e.g. 0821234567"),
}).superRefine((values, ctx) => {
  const issue = (path: string, message: string) => ctx.addIssue({ code: z.ZodIssueCode.custom, path: [path], message });
  if (values.nationality === "SOUTH_AFRICAN") {
    if (!/^\d{13}$/.test(values.idNumber)) issue("idNumber", "Enter a valid 13-digit SA ID number");
    // A permanent resident's ID number (11th digit not 0) says they are a
    // citizen of another country: ask which.
    else if (values.idNumber[10] !== "0" && !values.citizenshipCountry) {
      issue("citizenshipCountry", "Choose the country this permanent resident is a citizen of");
    }
  } else {
    if (!values.dateOfBirth) issue("dateOfBirth", "Date of birth is required");
    else if (values.dateOfBirth > new Date().toISOString().slice(0, 10)) issue("dateOfBirth", "Can't be in the future");
    if (!values.gender) issue("gender", "Choose the patient's sex");
    if (!values.citizenshipCountry) issue("citizenshipCountry", "Choose the country they are a citizen of");
    if (values.nationality === "NON_SOUTH_AFRICAN") {
      if (values.citizenshipCountry === "ZA") issue("citizenshipCountry", "A Non-South African isn't a citizen of South Africa");
      if (!values.passportNumber && !values.asylumNumber) {
        issue("passportNumber", "Enter a passport or an asylum / refugee permit number (or choose Non-Documented)");
      }
    }
  }

  if (values.hasDependants === "YES") {
    const issue = (index: number, field: string, message: string) =>
      ctx.addIssue({ code: z.ZodIssueCode.custom, path: ["dependants", index, field], message });
    const codes = new Set<string>();
    values.dependants.forEach((d, i) => {
      if (!d.firstName) issue(i, "firstName", "First name is required");
      if (!d.lastName) issue(i, "lastName", "Surname is required");
      if (!d.relationship) issue(i, "relationship", "Choose the relationship");
      if (d.relationship === "OTHER" && !d.relationshipOther) issue(i, "relationshipOther", "Say how they are related");
      if (d.idNumber && !/^\d{13}$/.test(d.idNumber)) issue(i, "idNumber", "Enter a valid 13-digit SA ID number");
      if (!d.idNumber && d.age && !(/^\d{1,3}$/.test(d.age) && Number(d.age) <= 120)) {
        issue(i, "age", "Enter an age from 0 to 120");
      }
      if (d.dependantCode) {
        if (!/^\d{1,3}$/.test(d.dependantCode)) issue(i, "dependantCode", "1 to 3 digits, e.g. 01");
        else if (codes.has(d.dependantCode)) issue(i, "dependantCode", "Another dependant has this code");
        codes.add(d.dependantCode);
      }
    });
  }

  if (values.hasMedicalAid === "YES" && !values.medicalAidProvider) {
    ctx.addIssue({
      code: z.ZodIssueCode.custom,
      path: ["medicalAidProvider"],
      message: "Enter the patient's medical aid",
    });
  }

  // A South African area code has 4 digits.
  if (values.employerCountry === "ZA" && values.employerPostalCode && !/^\d{4}$/.test(values.employerPostalCode)) {
    ctx.addIssue({
      code: z.ZodIssueCode.custom,
      path: ["employerPostalCode"],
      message: "A South African area code has 4 digits",
    });
  }

  // A next of kin is optional, but once started it needs all four parts.
  const started = values.nokFirstName || values.nokLastName || values.nokRelationship || values.nokContactNumber;
  if (!started) return;
  const required: Array<[keyof typeof values, string]> = [
    ["nokFirstName", "First name is required"],
    ["nokLastName", "Surname is required"],
    ["nokRelationship", "Choose the relationship"],
    ["nokContactNumber", "Contact number is required"],
  ];
  for (const [field, message] of required) {
    if (!values[field]) ctx.addIssue({ code: z.ZodIssueCode.custom, path: [field], message });
  }
});

export type RegisterPatientValues = z.infer<typeof registerPatientSchema>;
