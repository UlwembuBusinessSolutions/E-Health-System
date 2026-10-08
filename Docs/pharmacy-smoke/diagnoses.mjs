// The diagnosis catalogue: search as you type, pick a standard (ICD-10) diagnosis, or type a new one that is
// added to the catalogue so it can be counted later. Needs the clinic and doctor that prescribing.mjs creates.
import { readFileSync } from "node:fs";
import { call, check, expectStatus, summary } from "./lib.mjs";

const { adminToken } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const stamp = Date.now().toString().slice(-6);

const doctorLogin = await call("POST", "/api/v1/auth/login", { body: { email: "d.mokoena@test.example", password: "ChangeMe123!" } });
expectStatus("doctor login (run prescribing.mjs once first)", doctorLogin, 200);
const doctor = doctorLogin.body.accessToken;
const clinic = ((await call("GET", "/api/v1/facilities", { token: adminToken })).body.items ?? []).find((f) => f.name === "Test Clinic");
const api = (method, path, opts = {}) => call(method, path, { token: doctor, ...opts });

function saIdNumber(seed) {
  const body = `900101${String(5000 + (seed % 4000))}08`.slice(0, 12);
  let sum = 0;
  [...body].reverse().forEach((digit, index) => { let v = Number(digit); if (index % 2 === 0) { v *= 2; if (v > 9) v -= 9; } sum += v; });
  return body + String((10 - (sum % 10)) % 10);
}
let counter = 0;
async function consultation() {
  counter += 1;
  const patient = expectStatus("patient", await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: "Dia", lastName: `Gnosis${counter}`, idNumber: saIdNumber(Number(stamp.slice(-4)) + 200 + counter * 17), address: "1 Test St", contactNumber: `08244${stamp}`.slice(0, 9) + counter } }), 201);
  const visit = expectStatus("visit", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId: patient.body.id, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201);
  const draft = expectStatus("consultation", await api("POST", `/api/v1/visits/${visit.body.visit.id}/consultations`, { body: { vitalsBypassReason: "FOLLOW_UP_NO_CHANGE" } }), 201);
  return draft.body.id;
}
const add = (id, body) => api("POST", `/api/v1/consultations/${id}/diagnoses`, { body: { isPrimary: false, certainty: "PROVISIONAL", ...body } });
const sign = (id) => api("POST", `/api/v1/consultations/${id}/sign`, { body: { outcome: "FINISH_NO_MEDICATION" } });
const search = async (q) => (await api("GET", `/api/v1/diagnoses?q=${encodeURIComponent(q)}`)).body.items;

console.log("\n== Search as you type");
const byName = await search("bronch");
check("typing a name finds the standard diagnosis with its ICD-10 code", byName[0]?.name === "Acute bronchitis" && byName[0].code === "J20.9" && byName[0].source === "ICD10", JSON.stringify(byName[0]));
const byCode = await search("j20");
check("typing a code finds it too", byCode[0]?.code === "J20.9");
check("an exact code is listed first", (await search("I10"))[0]?.code === "I10");
check("one letter returns nothing", (await search("a")).length === 0);
check("results are limited so the box stays short", (await search("in")).length <= 15);
check("a search with % in it does not turn into a wildcard", (await search("%%")).length === 0);

console.log("\n== Pick a diagnosis, or type one");
const first = await consultation();
const bronchitis = byName[0];
const picked = await add(first, { diagnosisId: bronchitis.id, isPrimary: true });
check("picking from the list stores the code and the catalogue link", picked.status === 201 && picked.body.code === "J20.9" && picked.body.codingSystem === "ICD-10" && picked.body.diagnosisId === bronchitis.id && picked.body.diagnosisText === "Acute bronchitis", JSON.stringify(picked.body));

const second = await consultation();
const typedSame = await add(second, { diagnosisText: "  ACUTE   bronchitis " });
check("typing the same name differently still lands on the same catalogue entry", typedSame.body.diagnosisId === bronchitis.id && typedSame.body.code === "J20.9", JSON.stringify(typedSame.body));

const newName = `Tick bite fever ${stamp}`;
const typedNew = await add(second, { diagnosisText: newName });
check("a diagnosis that is not there is added to the catalogue (CUSTOM, no code)", typedNew.status === 201 && typedNew.body.code === null && typedNew.body.codingSystem === "CUSTOM" && !!typedNew.body.diagnosisId, JSON.stringify(typedNew.body));
const third = await consultation();
const typedAgain = await add(third, { diagnosisText: newName.toUpperCase().replace(" ", "  ") });
check("another doctor typing it again reuses the same entry, not a duplicate", typedAgain.body.diagnosisId === typedNew.body.diagnosisId);
const found = await search(`tick bite fever ${stamp}`);
check("and it now appears when searching", found.some((d) => d.id === typedNew.body.diagnosisId && d.source === "CUSTOM"));

console.log("\n== Bad input");
check("neither a pick nor a name is refused (400)", (await add(first, {})).status === 400);
check("an unknown catalogue id is refused (400)", (await add(first, { diagnosisId: "00000000-0000-0000-0000-000000000000" })).status === 400);
check("a name over 200 characters is refused (400)", (await add(first, { diagnosisText: "x".repeat(201) })).status === 400);

console.log("\n== Counting for analysis");
for (const id of [first, second, third]) expectStatus("sign", await sign(id), 200);
const counts = (await api("GET", "/api/v1/diagnoses/summary")).body;
const bronchitisCount = counts.items.find((row) => row.name === "Acute bronchitis");
const tickCount = counts.items.find((row) => row.name === newName);
check("the summary counts each diagnosis across signed consultations", bronchitisCount?.total >= 2 && bronchitisCount.code === "J20.9" && tickCount?.total === 2, JSON.stringify([bronchitisCount, tickCount]));
check("most frequent first", counts.items.every((row, i, all) => i === 0 || all[i - 1].total >= row.total));
const future = (await api("GET", "/api/v1/diagnoses/summary?from=2099-01-01&to=2099-01-31")).body;
check("a period with nothing in it is an empty list", future.items.length === 0 && future.from === "2099-01-01");

console.log("\n== Amending keeps the link");
const amended = await api("POST", `/api/v1/consultations/${first}/amend`, { body: { allergyStatus: "UNKNOWN", diagnoses: [{ diagnosisId: bronchitis.id, isPrimary: true, certainty: "CONFIRMED" }], outcome: "FINISH_NO_MEDICATION", amendmentReason: "Confirmed after review" } });
check("the amended version still carries the code and catalogue link", amended.status === 201 && amended.body.diagnoses[0]?.code === "J20.9" && amended.body.diagnoses[0].diagnosisId === bronchitis.id, JSON.stringify(amended.body.diagnoses));

summary();
