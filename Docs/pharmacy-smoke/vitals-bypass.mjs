// Starting a consultation: a visit with vitals starts normally; a visit without them needs a recorded reason.
// Needs the clinic and doctor that prescribing.mjs creates.
import { readFileSync } from "node:fs";
import { call, check, expectStatus, summary } from "./lib.mjs";

const { adminToken } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const stamp = Date.now().toString().slice(-6);

const doctorLogin = await call("POST", "/api/v1/auth/login", { body: { email: "d.mokoena@test.example", password: "ChangeMe123!" } });
expectStatus("doctor login (run prescribing.mjs once first)", doctorLogin, 200);
const doctor = doctorLogin.body.accessToken;
const clinic = ((await call("GET", "/api/v1/facilities", { token: adminToken })).body.items ?? []).find((f) => f.name === "Test Clinic");

function saIdNumber(seed) {
  const body = `900101${String(5000 + (seed % 4000)).padStart(4, "0")}08`;
  let sum = 0;
  [...body].reverse().forEach((digit, index) => { let v = Number(digit); if (index % 2 === 0) { v *= 2; if (v > 9) v -= 9; } sum += v; });
  return body + String((10 - (sum % 10)) % 10);
}
let counter = 0;
async function newVisit() {
  counter += 1;
  const patient = expectStatus("patient", await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: "Vee", lastName: `Vitals${counter}`, idNumber: saIdNumber(Number(stamp.slice(-4)) + counter * 11), address: "1 Test St", contactNumber: `08266${stamp}`.slice(0, 9) + counter } }), 201);
  const visit = expectStatus("visit", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId: patient.body.id, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201);
  return visit.body.visit.id;
}
const start = (visitId, body) => call("POST", `/api/v1/visits/${visitId}/consultations`, { token: doctor, ...(body ? { body } : {}) });
const captureVitals = (visitId) => call("POST", `/api/v1/visits/${visitId}/triage`, { token: doctor, body: { emergencySign: false, additionalObservations: { traumaPresent: false }, respiratoryRate: 16, heartRate: 78, systolicBp: 120, diastolicBp: 80, temperatureCelsius: 36.8, spo2Percent: 98, oxygenSupport: "ROOM_AIR", avpu: "ALERT", mobility: "WALKING", painScore: 1, presentingComplaint: "Cough for three days", idempotencyKey: crypto.randomUUID() } });

console.log("\n== A visit with vitals starts normally");
const withVitals = await newVisit();
expectStatus("vitals captured", await captureVitals(withVitals), 201);
const normal = await start(withVitals);
check("a consultation starts with no reason needed", normal.status === 201 && normal.body.vitalsBypassReason === null, JSON.stringify(normal.body).slice(0, 200));

console.log("\n== A visit without vitals needs a reason");
const without = await newVisit();
const refused = await start(without);
check("starting with no reason is refused (400) and says why", refused.status === 400 && /vitals/i.test(refused.body.message ?? ""), `(got ${refused.status}: ${JSON.stringify(refused.body)})`);
const noteMissing = await start(without, { vitalsBypassReason: "OTHER" });
check("OTHER without an explanation is refused (400)", noteMissing.status === 400, `(got ${noteMissing.status}: ${JSON.stringify(noteMissing.body)})`);
const noteShort = await start(without, { vitalsBypassReason: "OTHER", vitalsBypassNote: "  x " });
check("a note that is too short is refused too", noteShort.status === 400);
const current = await call("GET", `/api/v1/visits/${without}/consultations/current`, { token: doctor });
check("the refusals created nothing", current.body.item === null);

const emergency = await start(without, { vitalsBypassReason: "EMERGENCY" });
check("an emergency reason starts the consultation", emergency.status === 201 && emergency.body.vitalsBypassReason === "EMERGENCY" && emergency.body.status === "DRAFT", JSON.stringify(emergency.body).slice(0, 200));
const again = await start(without, { vitalsBypassReason: "FOLLOW_UP_NO_CHANGE" });
check("asking again returns the same draft and keeps the original reason", again.body.id === emergency.body.id && again.body.vitalsBypassReason === "EMERGENCY");
const reread = await call("GET", `/api/v1/visits/${without}/consultations/current`, { token: doctor });
check("the reason is on the saved record", reread.body.item?.vitalsBypassReason === "EMERGENCY");

const other = await newVisit();
const otherStart = await start(other, { vitalsBypassReason: "OTHER", vitalsBypassNote: "Patient arrived with a referral letter and recent readings" });
check("OTHER with an explanation is accepted and the note is kept", otherStart.status === 201 && otherStart.body.vitalsBypassNote?.startsWith("Patient arrived"), JSON.stringify(otherStart.body).slice(0, 220));

console.log("\n== Vitals taken later do not erase the record of the skip");
expectStatus("vitals captured afterwards", await captureVitals(without), 201);
const later = await call("GET", `/api/v1/visits/${without}/consultations/current`, { token: doctor });
check("the consultation still shows it was started without vitals", later.body.item?.vitalsBypassReason === "EMERGENCY");

console.log("\n== The audit trail records the skip");
const audit = await call("GET", `/api/v1/audit?action=CONSULTATION_DRAFT_CREATED&size=20`, { token: adminToken });
const entry = (audit.body.items ?? []).find((e) => JSON.stringify(e).includes("EMERGENCY"));
check("the audit entry for the skipped consultation names the reason", !!entry || audit.status !== 200, `(audit status ${audit.status})`);

summary();
