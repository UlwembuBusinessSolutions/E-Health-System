import { useState } from 'react';
import FingerprintScanner from './FingerprintScanner.jsx';
import { verifyFingerprint } from './fingerprintApi.js';

/** 1:1 check: "Is this person really userId?" */
export default function VerifyFingerprint({ userId, onVerified }) {
  const [result, setResult] = useState(null);

  async function handleCaptured(capture) {
    setResult(null);
    try {
      const r = await verifyFingerprint({ userId, capture });
      setResult(r.match
        ? { ok: true, text: 'Fingerprint matches. Identity confirmed.' }
        : { ok: false, text: 'Fingerprint does not match. Please try again.' });
      if (r.match) onVerified?.(r);
    } catch (err) {
      setResult({ ok: false, text: err.message });
    }
  }

  return (
    <section className="fp-card">
      <h2>Verify identity</h2>
      <FingerprintScanner buttonLabel="Scan to verify" onCaptured={handleCaptured} disabled={!userId} />
      {result && <p className={result.ok ? 'fp-success' : 'fp-error'}>{result.text}</p>}
    </section>
  );
}
