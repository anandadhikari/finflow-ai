import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';

import { FileUpload } from '@/components/common/FileUpload';

describe('FileUpload', () => {
  it('accepts a valid file and shows name, size and a clear button', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    const { rerender } = render(
      <FileUpload
        accept={['.csv']}
        maxSizeMb={5}
        value={null}
        onChange={onChange}
        hint="One CSV file."
      />,
    );
    const input = screen.getByLabelText('Choose a file or drop it here');
    const file = new File(['a,b\n1,2'], 'settlement.csv', { type: 'text/csv' });
    await user.upload(input, file);
    expect(onChange).toHaveBeenCalledWith(file);
    expect(screen.getByText('One CSV file.')).toBeInTheDocument();

    rerender(<FileUpload accept={['.csv']} maxSizeMb={5} value={file} onChange={onChange} />);
    expect(screen.getByText('settlement.csv')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Remove settlement.csv' }));
    expect(onChange).toHaveBeenLastCalledWith(null);
  });

  it('rejects a file with the wrong extension', async () => {
    const user = userEvent.setup({ applyAccept: false });
    const onChange = vi.fn();
    render(<FileUpload accept={['.csv']} maxSizeMb={5} onChange={onChange} />);
    const file = new File(['data'], 'notes.txt', { type: 'text/plain' });
    await user.upload(screen.getByLabelText('Choose a file or drop it here'), file);
    expect(screen.getByRole('alert')).toHaveTextContent('File type not allowed. Use: .csv.');
    expect(onChange).toHaveBeenCalledWith(null);
  });

  it('rejects a file larger than the size limit', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(<FileUpload accept={['.csv']} maxSizeMb={0.000001} onChange={onChange} />);
    const file = new File(['abc'], 'large.csv', { type: 'text/csv' });
    await user.upload(screen.getByLabelText('Choose a file or drop it here'), file);
    expect(screen.getByRole('alert')).toHaveTextContent('File must be 0.000001 MB or smaller.');
    expect(onChange).toHaveBeenCalledWith(null);
  });

  it('shows a server error passed through the error prop', () => {
    render(
      <FileUpload
        accept={['.csv']}
        maxSizeMb={5}
        onChange={() => undefined}
        error="Line 3: amount is not a number."
      />,
    );
    expect(screen.getByRole('alert')).toHaveTextContent('Line 3: amount is not a number.');
  });
});
