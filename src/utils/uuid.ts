// Always use this instead of crypto.randomUUID() directly.
//
// crypto.randomUUID() only exists in a *secure context* — HTTPS or localhost.
// The deployed app is served over plain HTTP on its own port, so on the server
// the call is simply undefined and whatever needed an id throws
// "crypto.randomUUID is not a function". It works in local development because
// localhost counts as secure, which is exactly why this keeps slipping
// through: the failure only ever appears in production.
//
// crypto.getRandomValues() is NOT restricted to secure contexts, so an
// insecure origin still gets real CSPRNG bytes; only the last resort falls
// back to Math.random(), which matters because these ids include idempotency
// keys and the offline outbox's clientRecordId, where a collision would merge
// two different records.
export function generateUUID(): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return crypto.randomUUID();
  }

  if (typeof crypto !== "undefined" && typeof crypto.getRandomValues === "function") {
    const bytes = crypto.getRandomValues(new Uint8Array(16));
    bytes[6] = (bytes[6] & 0x0f) | 0x40; // version 4
    bytes[8] = (bytes[8] & 0x3f) | 0x80; // RFC 4122 variant
    const hex: string[] = [];
    for (let index = 0; index < bytes.length; index += 1) {
      hex.push(bytes[index].toString(16).padStart(2, "0"));
    }
    return (
      hex.slice(0, 4).join("") +
      "-" +
      hex.slice(4, 6).join("") +
      "-" +
      hex.slice(6, 8).join("") +
      "-" +
      hex.slice(8, 10).join("") +
      "-" +
      hex.slice(10, 16).join("")
    );
  }

  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = Math.random() * 16 | 0;
    const v = c === "x" ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}
