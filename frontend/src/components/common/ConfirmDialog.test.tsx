import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';

import { ConfirmDialog } from '@/components/common/ConfirmDialog';
import { Button } from '@/components/ui/button';

function Harness({
  onConfirm,
  tone = 'destructive',
}: {
  onConfirm: () => void | Promise<void>;
  tone?: 'default' | 'destructive';
}) {
  const [open, setOpen] = useState(false);
  return (
    <>
      <Button onClick={() => setOpen(true)}>Open confirm</Button>
      <ConfirmDialog
        open={open}
        onOpenChange={setOpen}
        title="Cancel transaction"
        description="The transaction can no longer be cancelled after this action."
        confirmLabel="Cancel transaction"
        cancelLabel="Keep transaction"
        tone={tone}
        onConfirm={onConfirm}
      />
    </>
  );
}

describe('ConfirmDialog', () => {
  it('closes on Cancel and Escape without confirming', async () => {
    const user = userEvent.setup();
    const onConfirm = vi.fn();
    render(<Harness onConfirm={onConfirm} />);
    await user.click(screen.getByRole('button', { name: 'Open confirm' }));
    expect(await screen.findByRole('dialog', { name: 'Cancel transaction' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Keep transaction' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());

    await user.click(screen.getByRole('button', { name: 'Open confirm' }));
    await screen.findByRole('dialog', { name: 'Cancel transaction' });
    await user.keyboard('{Escape}');
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it('runs an async confirm once and blocks closing while busy', async () => {
    const user = userEvent.setup();
    let finishConfirm: (() => void) | undefined;
    const onConfirm = vi.fn(
      () =>
        new Promise<void>((resolve) => {
          finishConfirm = resolve;
        }),
    );
    render(<Harness onConfirm={onConfirm} />);
    await user.click(screen.getByRole('button', { name: 'Open confirm' }));
    await screen.findByRole('dialog', { name: 'Cancel transaction' });

    const confirmButton = screen.getByRole('button', { name: 'Cancel transaction' });
    await user.click(confirmButton);
    expect(onConfirm).toHaveBeenCalledTimes(1);
    const workingButton = screen.getByRole('button', { name: 'Working…' });
    expect(workingButton).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Keep transaction' })).toBeDisabled();

    await user.keyboard('{Escape}');
    expect(screen.getByRole('dialog', { name: 'Cancel transaction' })).toBeInTheDocument();

    finishConfirm?.();
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
  });
});
