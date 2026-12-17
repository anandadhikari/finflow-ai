export function generateIdempotencyKey(): string {
  try {
    return crypto.randomUUID();
  } catch {
    const random = Math.random().toString(16).slice(2);
    return `idem-${Date.now()}-${random}`;
  }
}
