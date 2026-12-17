type Listener = () => void;

const listeners = new Set<Listener>();

/** Emit when the session ended (refresh failed) so the router can send the user to login. */
export function notifySessionExpired(): void {
  for (const listener of listeners) listener();
}

export function subscribeSessionExpired(listener: Listener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}
