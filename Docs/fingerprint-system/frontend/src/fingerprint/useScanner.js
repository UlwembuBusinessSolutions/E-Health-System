import { useCallback, useEffect, useRef, useState } from 'react';
import { checkAgent, startScan } from './scannerAgent.js';

const STATUS_TEXT = {
  WAITING_FOR_FINGER: 'Place your finger on the scanner',
  FINGER_DETECTED: 'Finger detected, hold still…',
  PROCESSING: 'Processing…',
};

/**
 * React hook wrapping the whole capture flow.
 *
 *   const { phase, message, quality, preview, error, scan, cancel, reset } = useScanner();
 *   const capture = await scan();   // null if it failed or was cancelled
 *
 * phase: 'idle' | 'checking' | 'scanning' | 'captured' | 'error'
 */
export function useScanner({ timeoutMs = 15000 } = {}) {
  const [phase, setPhase] = useState('idle');
  const [message, setMessage] = useState('');
  const [quality, setQuality] = useState(null);
  const [preview, setPreview] = useState(null);
  const [error, setError] = useState(null);
  const cancelRef = useRef(null);

  // Stop any running scan if the component unmounts.
  useEffect(() => () => cancelRef.current?.(), []);

  const scan = useCallback(async () => {
    setError(null);
    setQuality(null);
    setPreview(null);
    setPhase('checking');
    setMessage('Connecting to scanner…');

    try {
      await checkAgent();

      setPhase('scanning');
      setMessage(STATUS_TEXT.WAITING_FOR_FINGER);
      const { promise, cancel } = startScan({
        timeoutMs,
        onStatus: (state) => setMessage(STATUS_TEXT[state] ?? state),
        onQuality: ({ score, ok, message: text }) => {
          setQuality(score);
          if (!ok) setMessage(text);
        },
      });
      cancelRef.current = cancel;

      const capture = await promise;
      setQuality(capture.quality);
      setPreview(`data:image/png;base64,${capture.image}`);
      setPhase('captured');
      setMessage('Fingerprint captured');
      return capture;
    } catch (err) {
      setError(err);
      setPhase('error');
      setMessage(err.code === 'CANCELLED' ? 'Scan cancelled' : err.message);
      return null;
    } finally {
      cancelRef.current = null;
    }
  }, [timeoutMs]);

  const cancel = useCallback(() => cancelRef.current?.(), []);

  const reset = useCallback(() => {
    setPhase('idle');
    setMessage('');
    setQuality(null);
    setPreview(null);
    setError(null);
  }, []);

  return { phase, message, quality, preview, error, scan, cancel, reset, busy: phase === 'checking' || phase === 'scanning' };
}
