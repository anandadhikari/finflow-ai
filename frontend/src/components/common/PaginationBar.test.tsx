import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';

import { PaginationBar } from '@/components/common/PaginationBar';

describe('PaginationBar', () => {
  it('disables Previous on the first page and enables Next', async () => {
    const user = userEvent.setup();
    const onPageChange = vi.fn();
    render(
      <PaginationBar
        page={0}
        totalPages={3}
        totalElements={45}
        size={20}
        onPageChange={onPageChange}
      />,
    );
    expect(screen.getByText('45 results')).toBeInTheDocument();
    expect(screen.getByText('Page 1 of 3')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Next page' }));
    expect(onPageChange).toHaveBeenCalledWith(1);
  });

  it('disables Next on the last page and calls onPageChange for Previous', async () => {
    const user = userEvent.setup();
    const onPageChange = vi.fn();
    render(
      <PaginationBar
        page={2}
        totalPages={3}
        totalElements={45}
        size={20}
        onPageChange={onPageChange}
      />,
    );
    expect(screen.getByText('Page 3 of 3')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Next page' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Previous page' }));
    expect(onPageChange).toHaveBeenCalledWith(1);
  });

  it('changes the page size through the labelled select', async () => {
    const user = userEvent.setup();
    const onSizeChange = vi.fn();
    render(
      <PaginationBar
        page={0}
        totalPages={1}
        totalElements={0}
        size={20}
        onPageChange={() => undefined}
        onSizeChange={onSizeChange}
      />,
    );
    expect(screen.getByText('0 results')).toBeInTheDocument();
    expect(screen.getByText('Page 1 of 1')).toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText('Rows per page'), '50');
    expect(onSizeChange).toHaveBeenCalledWith(50);
  });
});
