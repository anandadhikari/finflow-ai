import { renderHook } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import { useDocumentTitle } from '@/hooks/useDocumentTitle';

describe('useDocumentTitle', () => {
  it('sets the page title with the app suffix', () => {
    renderHook(() => useDocumentTitle('Transactions'));
    expect(document.title).toBe('Transactions · FinFlow AI');
  });
});
