import { useCallback, useEffect, useState } from 'react';

/** Countdown used after a 429 response so a submit waits for Retry-After seconds. */
export function useCooldown(): {
  remaining: number;
  start: (seconds: number) => void;
  isCoolingDown: boolean;
} {
  const [remaining, setRemaining] = useState(0);

  useEffect(() => {
    if (remaining <= 0) return undefined;
    const timer = window.setTimeout(() => {
      setRemaining((current) => Math.max(0, current - 1));
    }, 1000);
    return () => window.clearTimeout(timer);
  }, [remaining]);

  const start = useCallback((seconds: number) => {
    setRemaining(Math.max(0, Math.ceil(seconds)));
  }, []);

  return { remaining, start, isCoolingDown: remaining > 0 };
}
