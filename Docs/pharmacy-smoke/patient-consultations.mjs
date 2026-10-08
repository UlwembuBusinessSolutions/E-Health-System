// The patient's consultations across all their visits, newest first, with diagnoses. Needs the clinic and
// doctor that prescribing.mjs creates.
import { readFileSync } from "node:fs";
import { call, check, expectStatus, summary } from "./lib.mjs";

const { adminToken, facilityId: pharmacyId } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));

const doctorLogin = await call("POST", "/api/v1/auth/login", { body: { email: "d.mokoena@test.example", password: "ChangeMe123!" } });
expectStatus("doctor login (run prescribing.mjs once first)", doctorLogin, 200);
const doctor = doctorLogin.body.accessToken;
const clinic = ((await call("GET", "/api/v1/facilities", { token: adminToken })).body.items ?? []).find((f) => f.name === "Test Clinic");
const api = (method, path, opts = {}) => call(method, path, { token: doctor, ...opts });

function saIdNumber(seed) {
  // A random birth date as well as a sequence number: the scratch database fills up with earlier runs' patients.
  const pick = (low, high) => String(low + Math.floor(Math.random() * (high - low + 1))).padStart(2, "0");
  const body = `${pick(40, 99)}${pick(1, 12)}${pick(1, 28)}${String(5000 + (seed % 4000)).padStart(4, "0")}08`;
  let sum = 0;
  [...body].reverse().forEach((digit, index) => { let v = Number(digit); if (index % 2 === 0) { v *= 2; if (v > 9) v -= 9; } sum += v; });
  return body + String((10 - (sum % 10)) % 10);
}
const stamp = Date.now().toString().slice(-6);
const newPatient = async (lastName) =>
  expectStatus("patient", await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: "Hist", lastName: `${lastName}${stamp}`, idNumber: saIdNumber(Math.floor(Math.random() * 4000)), address: "1 Test St", contactNumber: `08299${stamp}`.slice(0, 9) + "1" } }), 201).body;
const openVisit = async (patientId) =>
  expectStatus("visit", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201).body.visit.id;
const start = (visitId, body = {}) => api("POST", `/api/v1/visits/${visitId}/consultations`, { body });
const list = async (patientId) => (await api("GET", `/api/v1/patients/${patientId}/consultations`)).body;

const patient = await newPatient("History");
check("a patient with no consultations has an empty list", (await list(patient.id)).items.length === 0);

console.log("\n== Two visits, two consultations");
const firstVisit = await openVisit(patient.id);
expectStatus("vitals", await api("POST", `/api/v1/visits/${firstVisit}/triage`, { body: { emergencySign: false, additionalObservations: { traumaPresent: false }, respiratoryRate: 16, heartRate: 78, systolicBp: 120, diastolicBp: 80, temperatureCelsius: 36.8, spo2Percent: 98, oxygenSupport: "ROOM_AIR", avpu: "ALERT", mobility: "WALKING", painScore: 1, presentingComplaint: "Cough", idempotencyKey: crypto.randomUUID() } }), 201);
const first = expectStatus("start", await start(firstVisit), 201).body;
expectStatus("notes", await api("PATCH", `/api/v1/consultations/${first.id}`, { body: { allergyStatus: "NONE_KNOWN", examinationNotes: "Chest clear" } }), 200);
const bronchitis = (await api("GET", "/api/v1/diagnoses?q=bronch")).body.items[0];
expectStatus("diagnosis", await api("POST", `/api/v1/consultations/${first.id}/diagnoses`, { body: { diagnosisId: bronchitis.id, isPrimary: true, certainty: "CONFIRMED" } }), 201);
expectStatus("sign", await api("POST", `/api/v1/consultations/${first.id}/sign`, { body: { outcome: "FINISH_NO_MEDICATION" } }), 200);
const secondVisit = await openVisit(patient.id);
expectStatus("vitals", await api("POST", `/api/v1/visits/${secondVisit}/triage`, { body: { emergencySign: false, additionalObservations: { traumaPresent: false }, respiratoryRate: 16, heartRate: 80, systolicBp: 118, diastolicBp: 78, temperatureCelsius: 37.0, spo2Percent: 98, oxygenSupport: "ROOM_AIR", avpu: "ALERT", mobility: "WALKING", painScore: 1, presentingComplaint: "Back pain", idempotencyKey: crypto.randomUUID() } }), 201);
const second = expectStatus("start", await start(secondVisit), 201).body;
expectStatus("diagnosis", await api("POST", `/api/v1/consultations/${second.id}/diagnoses`, { body: { diagnosisText: `Strained back ${stamp}`, isPrimary: true, certainty: "PROVISIONAL" } }), 201);

const both = (await list(patient.id)).items;
check("both consultations are listed, the one in progress first", both.length === 2 && both[0].consultation.id === second.id && both[1].consultation.id === first.id, JSON.stringify(both.map((e) => e.consultation.status)));
check("each says which visit it belongs to, when, and where", both.every((e) => !!e.visitDateTime && e.facilityName === "Test Clinic") && both[0].consultation.visitId === secondVisit && both[1].consultation.visitId === firstVisit);
check("with its diagnoses, codes included", both[1].consultation.diagnoses[0]?.code === "J20.9" && both[0].consultation.diagnoses[0]?.diagnosisText === `Strained back ${stamp}`);
check("and who consulted, and the status", both[0].consultation.status === "DRAFT" && both[1].consultation.status === "SIGNED" && !!both[1].consultation.signedByName && !!both[0].consultation.authorName);

console.log("\n== Amending replaces the original in the list");
const amended = await api("POST", `/api/v1/consultations/${first.id}/amend`, { body: { allergyStatus: "NONE_KNOWN", diagnoses: [{ diagnosisId: bronchitis.id, isPrimary: true, certainty: "CONFIRMED" }], outcome: "FINISH_NO_MEDICATION", amendmentReason: "Added a note" } });
expectStatus("amend", amended, 201);
const afterAmend = (await list(patient.id)).items;
const amendedRow = afterAmend.find((e) => e.consultation.visitId === firstVisit);
check("there is still one row for that visit, now the amended version", afterAmend.length === 2 && amendedRow.consultation.id === amended.body.id && amendedRow.consultation.supersedesConsultationId === first.id);

console.log("\n== Only this patient's");
const other = await newPatient("Other");
const otherVisit = await openVisit(other.id);
expectStatus("start", await start(otherVisit, { vitalsBypassReason: "EMERGENCY" }), 201);
check("another patient's consultation is not in the list", (await list(patient.id)).items.every((e) => e.consultation.visitId !== otherVisit));
check("and theirs has just their own", (await list(other.id)).items.length === 1);

console.log("\n== Consultations in progress");
const mine = (await api("GET", "/api/v1/consultations/in-progress")).body.items;
const mineHere = mine.find((e) => e.consultationId === second.id);
check("the doctor's unsigned consultation is listed with the patient, the visit and where", !!mineHere && mineHere.patientId === patient.id && mineHere.visitId === secondVisit && mineHere.patientName.includes("History") && mineHere.facilityName === "Test Clinic" && !!mineHere.patientMpi && !!mineHere.updatedAt, JSON.stringify(mineHere));
check("signed consultations are not", mine.every((e) => e.consultationId !== first.id && e.consultationId !== amended.body.id));
check("the other patient's unsigned one is there too, most recently saved first", mine.some((e) => e.visitId === otherVisit) && mine.every((e, i, all) => i === 0 || all[i - 1].updatedAt >= e.updatedAt));
expectStatus("sign", await api("POST", `/api/v1/consultations/${second.id}/sign`, { body: { outcome: "FINISH_NO_MEDICATION" } }), 200);
check("once signed it leaves the list", (await api("GET", "/api/v1/consultations/in-progress")).body.items.every((e) => e.consultationId !== second.id));
check("someone who has not started any sees an empty list", (await call("GET", "/api/v1/consultations/in-progress", { token: adminToken })).body.items.length === 0);

summary();
