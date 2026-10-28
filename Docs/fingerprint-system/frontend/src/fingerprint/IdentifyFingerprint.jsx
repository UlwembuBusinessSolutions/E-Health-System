import { useState } from 'react';
import FingerprintScanner from './FingerprintScanner.jsx';
import { identifyFingerprint } from './fingerprintApi.js';

/** 1:N check: "Who is this?" e.g. visitor or staff check-in at reception. */
export default function IdentifyFingerprint({ onIdentified }) {
  const [result, setResult] = useState(null);

  async function handleCaptured(capture) {
    setResult(null);
    try {
      const r = await identifyFingerprint({ capture });
      setResult(r.match
        ? { ok: true, text: `Recognised: user ${r.userId}` }
        : { ok: false, text: 'Fingerprint not recognised.' });
      if (r.match) onIdentified?.(r);
    } catch (err) {
      setResult({ ok: false, text: err.message });
    }
  }

  return (
    <section className="fp-card">
      <h2>Check in</h2>
      <FingerprintScanner buttonLabel="Scan to check in" onCaptured={handleCaptured} />
      {result && <p className={result.ok ? 'fp-success' : 'fp-error'}>{result.text}</p>}
    </section>
  );
}
