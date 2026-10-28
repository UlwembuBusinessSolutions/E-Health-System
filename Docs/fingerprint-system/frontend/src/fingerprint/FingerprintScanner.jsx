import { useScanner } from './useScanner.js';
import './fingerprint.css';

/**
 * Reusable "Scan fingerprint" button with live status, quality bar and preview.
 * Calls onCaptured(capture) after a successful scan; the parent decides what to do
 * with it (enroll, verify or identify).
 */
export default function FingerprintScanner({ onCaptured, buttonLabel = 'Scan fingerprint', disabled = false }) {
  const { phase, message, quality, preview, busy, scan, cancel } = useScanner();

  async function handleScan() {
    const capture = await scan();
    if (capture) await onCaptured(capture);
  }

  return (
    <div className="fp-scanner">
      <div className="fp-actions">
        {!busy ? (
          <button type="button" className="fp-button" onClick={handleScan} disabled={disabled}>
            {phase === 'error' || phase === 'captured' ? 'Scan again' : buttonLabel}
          </button>
        ) : (
          <button type="button" className="fp-button fp-secondary" onClick={cancel}>
            Cancel
          </button>
        )}
      </div>

      {message && (
        <p className={`fp-message ${phase === 'error' ? 'fp-error' : ''}`} role="status">
          {busy && <span className="fp-spinner" aria-hidden="true" />}
          {message}
        </p>
      )}

      {quality !== null && (
        <div className="fp-quality" aria-label={`Quality ${quality} of 100`}>
          <div className="fp-quality-bar" style={{ width: `${quality}%` }} data-good={quality >= 50} />
          <span>Quality {quality}</span>
        </div>
      )}

      {preview && <img className="fp-preview" src={preview} alt="Captured fingerprint" />}
    </div>
  );
}
