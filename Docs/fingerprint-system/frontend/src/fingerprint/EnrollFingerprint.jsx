import { useCallback, useEffect, useState } from 'react';
import FingerprintScanner from './FingerprintScanner.jsx';
import { deleteFingerprint, enrollFingerprint, listFingerprints } from './fingerprintApi.js';

const FINGERS = [
  'RIGHT_THUMB', 'RIGHT_INDEX', 'RIGHT_MIDDLE', 'RIGHT_RING', 'RIGHT_LITTLE',
  'LEFT_THUMB', 'LEFT_INDEX', 'LEFT_MIDDLE', 'LEFT_RING', 'LEFT_LITTLE',
];
const label = (f) => f.toLowerCase().replace('_', ' ');

/** Reception enrolls a person's finger. Make sure you have their consent first (POPIA). */
export default function EnrollFingerprint({ userId }) {
  const [finger, setFinger] = useState('RIGHT_INDEX');
  const [enrolled, setEnrolled] = useState([]);
  const [result, setResult] = useState(null);
  const [consent, setConsent] = useState(false);

  const refresh = useCallback(async () => {
    if (!userId) return;
    try {
      setEnrolled(await listFingerprints(userId));
    } catch (err) {
      setResult({ ok: false, text: err.message });
    }
  }, [userId]);

  useEffect(() => {
    refresh();
  }, [refresh]);

  async function handleCaptured(capture) {
    try {
      await enrollFingerprint({ userId, finger, capture });
      setResult({ ok: true, text: `${label(finger)} enrolled.` });
      refresh();
    } catch (err) {
      setResult({ ok: false, text: err.message });
    }
  }

  async function handleDelete(id) {
    if (!window.confirm('Delete this fingerprint permanently?')) return;
    try {
      await deleteFingerprint(id);
      refresh();
    } catch (err) {
      setResult({ ok: false, text: err.message });
    }
  }

  const taken = new Set(enrolled.map((e) => e.finger));

  return (
    <section className="fp-card">
      <h2>Enroll fingerprint</h2>

      <label className="fp-field">
        Finger
        <select value={finger} onChange={(e) => setFinger(e.target.value)}>
          {FINGERS.map((f) => (
            <option key={f} value={f} disabled={taken.has(f)}>
              {label(f)} {taken.has(f) ? '(enrolled)' : ''}
            </option>
          ))}
        </select>
      </label>

      <label className="fp-check">
        <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} />
        The person has given consent to store their fingerprint
      </label>

      <FingerprintScanner
        buttonLabel="Scan to enroll"
        onCaptured={handleCaptured}
        disabled={!userId || !consent || taken.has(finger)}
      />

      {result && <p className={result.ok ? 'fp-success' : 'fp-error'}>{result.text}</p>}

      {enrolled.length > 0 && (
        <ul className="fp-list">
          {enrolled.map((e) => (
            <li key={e.id}>
              <span>
                {label(e.finger)} · quality {e.quality} · {new Date(e.createdAt).toLocaleString()}
              </span>
              <button type="button" className="fp-link" onClick={() => handleDelete(e.id)}>
                Delete
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
