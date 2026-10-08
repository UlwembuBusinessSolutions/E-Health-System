// A patient sent to another facility and back comes to the doctor on a new visit. The doctor can carry on
// from the earlier consultation instead of starting again: notes, diagnoses and vitals come with it.
// Needs the clinic and doctor that prescribing.mjs creates.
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
async function newPatient(lastName) {
  const patient = expectStatus("patient", await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: "Con", lastName: `${lastName}${stamp}`, idNumber: saIdNumber(Math.floor(Math.random() * 4000)), address: "1 Test St", contactNumber: `08277${stamp}`.slice(0, 9) + "1" } }), 201);
  return patient.body;
}
const openVisit = async (patientId) =>
  expectStatus("visit", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201).body.visit.id;
const vitals = (visitId) => api("POST", `/api/v1/visits/${visitId}/triage`, { body: { emergencySign: false, additionalObservations: { traumaPresent: false }, respiratoryRate: 16, heartRate: 78, systolicBp: 120, diastolicBp: 80, temperatureCelsius: 36.8, spo2Percent: 98, oxygenSupport: "ROOM_AIR", avpu: "ALERT", mobility: "WALKING", painScore: 1, presentingComplaint: "Cough", idempotencyKey: crypto.randomUUID() } });
const current = async (visitId) => (await api("GET", `/api/v1/visits/${visitId}/consultations/current`)).body.item;
const continuable = async (visitId) => (await api("GET", `/api/v1/visits/${visitId}/consultations/continuable`)).body.item;
const start = (visitId, body = {}) => api("POST", `/api/v1/visits/${visitId}/consultations`, { body });
// Moves the patient's ticket to another facility; the destination gets a new visit that points back at this one.
async function transfer(patientId, fromFacilityId, toFacilityId, lastName) {
  const queue = await call("GET", `/api/v1/queue?facilityId=${fromFacilityId}&search=${encodeURIComponent(lastName)}`, { token: adminToken });
  const entry = queue.body.items.find((item) => item.patientId === patientId);
  const moved = expectStatus("transfer", await call("POST", `/api/v1/queue/tokens/${entry.token.id}/transfer`, { token: adminToken, body: { destinationFacilityId: toFacilityId, reason: "test" } }), 200);
  return moved.body.token.visitId;
}

console.log("\n== The first consultation, then sent away");
const patient = await newPatient("Return");
const firstVisit = await openVisit(patient.id);
expectStatus("vitals", await vitals(firstVisit), 201);
const first = expectStatus("start", await start(firstVisit), 201).body;
expectStatus("notes", await api("PATCH", `/api/v1/consultations/${first.id}`, { body: { relevantHistory: "Cough for three days", currentMedications: "None", allergyStatus: "KNOWN", allergyDetail: "Penicillin", examinationNotes: "Chest clear", investigationsNotes: "Chest x-ray ordered", treatmentPlan: "Review after the x-ray", prescriptionDraft: "{\"prescribe\":false,\"entries\":[]}" } }), 200);
const bronchitis = (await api("GET", "/api/v1/diagnoses?q=bronch")).body.items[0];
expectStatus("diagnosis", await api("POST", `/api/v1/consultations/${first.id}/diagnoses`, { body: { diagnosisId: bronchitis.id, isPrimary: true, certainty: "PROVISIONAL" } }), 201);
expectStatus("diagnosis", await api("POST", `/api/v1/consultations/${first.id}/diagnoses`, { body: { diagnosisText: `Chest wall pain ${stamp}`, isPrimary: false, certainty: "PROVISIONAL" } }), 201);
check("nothing earlier to continue on the first visit", (await continuable(firstVisit)) === null);
expectStatus("sign", await api("POST", `/api/v1/consultations/${first.id}/sign`, { body: { outcome: "REFER_OR_TRANSFER", destinationFacilityId: pharmacyId } }), 200);
const awayVisit = await transfer(patient.id, pharmacyId, clinic.id, patient.lastName).catch((error) => { console.log(error.message); return null; });
check("(set-up) the patient is back at the clinic on a new visit", !!awayVisit);

console.log("\n== Coming back on a new visit");
const offer = await continuable(awayVisit);
check("the new visit offers the earlier consultation", offer?.consultationId === first.id, JSON.stringify(offer));
check("saying where and when it was, and what was decided", offer?.facilityName === "Test Clinic" && !!offer?.signedAt && offer?.outcome === "REFER_OR_TRANSFER" && !!offer?.signedByName);
check("with its diagnoses", offer?.diagnoses.length === 2 && offer.diagnoses[0].code === "J20.9");
check("and where the vitals were taken", offer?.vitalsVisitId === firstVisit);
check("nothing is offered on a visit that has its own consultation", (await continuable(firstVisit)) === null);
const stranger = await newPatient("Stranger");
check("nothing is offered for an unrelated patient's visit", (await continuable(await openVisit(stranger.id))) === null);

console.log("\n== Starting");
check("without continuing, a visit with no vitals still asks why (400)", (await start(awayVisit)).status === 400);
check("continuing something that is not on this chain is refused (400)", (await start(awayVisit, { continueFromConsultationId: "00000000-0000-0000-0000-000000000000" })).status === 400);
const unrelatedVisit = await openVisit(stranger.id);
check("a stranger's visit cannot continue this consultation (400)", (await start(unrelatedVisit, { vitalsBypassReason: "EMERGENCY", continueFromConsultationId: first.id })).status === 400);
const carried = await start(awayVisit, { continueFromConsultationId: first.id });
check("continuing starts a draft on the new visit, with no need for a reason", carried.status === 201 && carried.body.status === "DRAFT" && carried.body.visitId === awayVisit && carried.body.vitalsBypassReason === null, JSON.stringify(carried.body).slice(0, 200));
const draft = carried.body;
check("the notes come with it", draft.relevantHistory === "Cough for three days" && draft.allergyStatus === "KNOWN" && draft.allergyDetail === "Penicillin" && draft.examinationNotes === "Chest clear" && draft.investigationsNotes === "Chest x-ray ordered" && draft.treatmentPlan === "Review after the x-ray");
check("so do the diagnoses, with their codes and catalogue links", draft.diagnoses.length === 2 && draft.diagnoses[0].code === "J20.9" && draft.diagnoses[0].diagnosisId === bronchitis.id && draft.diagnoses[0].isPrimary && draft.diagnoses[1].code === null && !!draft.diagnoses[1].diagnosisId);
check("it says which consultation it carries on from", draft.continuedFrom?.consultationId === first.id && draft.continuedFrom.visitId === firstVisit && draft.continuedFrom.vitalsVisitId === firstVisit);
check("the prescription starts empty", draft.prescriptionDraft === null);
const again = await start(awayVisit, { continueFromConsultationId: first.id });
check("starting again returns the same draft", again.status === 201 && again.body.id === draft.id);
check("the earlier consultation is untouched", (await api("GET", `/api/v1/visits/${firstVisit}/consultations/current`)).body.item.status === "SIGNED");
check("and is no longer offered while the draft is open", (await continuable(awayVisit)) === null);

console.log("\n== Carrying on, then signing");
expectStatus("edit", await api("PATCH", `/api/v1/consultations/${draft.id}`, { body: { relevantHistory: "Cough for three days", allergyStatus: "KNOWN", allergyDetail: "Penicillin", examinationNotes: "Chest clear", investigationsNotes: "X-ray: consolidation right base", treatmentPlan: "Start antibiotics" } }), 200);
const signed = expectStatus("sign", await api("POST", `/api/v1/consultations/${draft.id}/sign`, { body: { outcome: "FINISH_NO_MEDICATION" } }), 200).body;
check("it signs like any other and keeps the link", signed.status === "SIGNED" && signed.continuedFrom?.consultationId === first.id);
const afterwards = await current(awayVisit);
check("the new visit shows it, with the link, after a reload", afterwards.id === draft.id && afterwards.continuedFrom?.facilityName === "Test Clinic");
check("the earlier one still holds what was recorded then", (await current(firstVisit)).investigationsNotes === "Chest x-ray ordered");
const history = (await api("GET", `/api/v1/visits/${awayVisit}/consultations`)).body.items;
check("the history of the new visit lists just its own consultation", history.length === 1 && history[0].id === draft.id);

console.log("\n== Counting for analysis");
const counts = (await api("GET", "/api/v1/diagnoses/summary")).body.items;
const wallPain = counts.find((row) => row.name === `Chest wall pain ${stamp}`);
check("a diagnosis carried over is counted once for the episode, not twice", wallPain?.total === 1, JSON.stringify(wallPain));

summary();
