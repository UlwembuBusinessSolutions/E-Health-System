import { useState } from 'react';
import EnrollFingerprint from './fingerprint/EnrollFingerprint.jsx';
import VerifyFingerprint from './fingerprint/VerifyFingerprint.jsx';
import IdentifyFingerprint from './fingerprint/IdentifyFingerprint.jsx';

/**
 * Demo reception page. In your real app, drop the three components into your own
 * screens and pass the selected person's ID as userId.
 */
export default function App() {
  const [userId, setUserId] = useState('');
  const [tab, setTab] = useState('enroll');

  return (
    <main style={{ fontFamily: 'system-ui, sans-serif', padding: 24 }}>
      <h1 style={{ fontSize: 22, fontWeight: 500 }}>Reception fingerprint</h1>

      <nav style={{ display: 'flex', gap: 8, marginBottom: 16 }}>
        {['enroll', 'verify', 'identify'].map((t) => (
          <button key={t} onClick={() => setTab(t)} style={{ fontWeight: tab === t ? 600 : 400 }}>
            {t[0].toUpperCase() + t.slice(1)}
          </button>
        ))}
      </nav>

      {tab !== 'identify' && (
        <label className="fp-field" style={{ maxWidth: 480 }}>
          Person ID
          <input value={userId} onChange={(e) => setUserId(e.target.value.trim())} placeholder="e.g. EMP-1042" />
        </label>
      )}

      {tab === 'enroll' && <EnrollFingerprint key={userId} userId={userId} />}
      {tab === 'verify' && <VerifyFingerprint userId={userId} />}
      {tab === 'identify' && <IdentifyFingerprint />}
    </main>
  );
}
