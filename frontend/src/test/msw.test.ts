import { describe, expect, it, vi } from 'vitest';

describe('MSW test server', () => {
  it('rejects requests that have no handler', async () => {
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    await expect(fetch('http://localhost:8080/api/v1/unhandled')).rejects.toThrow();
    expect(errorSpy).toHaveBeenCalled();
  });
});
