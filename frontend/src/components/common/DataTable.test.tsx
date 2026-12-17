import type { ColumnDef } from '@tanstack/react-table';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';

import { DataTable } from '@/components/common/DataTable';
import { Button } from '@/components/ui/button';

interface Row {
  id: string;
  name: string;
  state: string;
}

const columns: ColumnDef<Row, unknown>[] = [
  {
    accessorKey: 'name',
    header: 'Name',
    cell: ({ row }) => <a href={`/rows/${row.original.id}`}>{row.original.name}</a>,
  },
  {
    accessorKey: 'state',
    header: 'State',
  },
];

const rows: Row[] = [
  { id: '1', name: 'Alpha', state: 'Open' },
  { id: '2', name: 'Beta', state: 'Closed' },
];

describe('DataTable', () => {
  it('renders rows inside an accessible named region and runs row clicks', async () => {
    const user = userEvent.setup();
    const onRowClick = vi.fn();
    render(
      <DataTable
        columns={columns}
        data={rows}
        caption="People table"
        tableLabel="People region"
        onRowClick={onRowClick}
      />,
    );
    expect(screen.getByRole('region', { name: 'People region' })).toBeInTheDocument();
    expect(screen.getByRole('table', { name: 'People table' })).toBeInTheDocument();
    expect(screen.getByRole('columnheader', { name: 'Name' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Alpha' })).toHaveAttribute('href', '/rows/1');
    expect(screen.getByRole('link', { name: 'Beta' })).toBeInTheDocument();

    // Links inside a clickable row keep their own action and do not trigger the row handler.
    await user.click(screen.getByRole('link', { name: 'Alpha' }));
    expect(onRowClick).not.toHaveBeenCalled();

    await user.click(screen.getByText('Closed'));
    expect(onRowClick).toHaveBeenCalledWith(rows[1]);
  });

  it('shows skeleton rows while loading and hides the empty state', () => {
    const { container } = render(
      <DataTable columns={columns} data={[]} caption="People table" isLoading skeletonRows={3} />,
    );
    expect(screen.getByRole('region', { name: 'People table' })).toHaveAttribute(
      'aria-busy',
      'true',
    );
    expect(container.querySelectorAll('.animate-pulse').length).toBeGreaterThan(0);
    expect(screen.queryByRole('heading', { name: 'No results' })).not.toBeInTheDocument();
  });

  it('shows the empty state with an action when there are no rows', () => {
    render(
      <DataTable
        columns={columns}
        data={[]}
        caption="Empty table"
        emptyTitle="No transactions yet"
        emptyDescription="Create the first transaction."
        emptyAction={<Button>New transaction</Button>}
      />,
    );
    expect(screen.getByRole('heading', { name: 'No transactions yet' })).toBeInTheDocument();
    expect(screen.getByText('Create the first transaction.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'New transaction' })).toBeInTheDocument();
  });

  it('renders the error slot instead of rows', () => {
    render(
      <DataTable
        columns={columns}
        data={rows}
        caption="People table"
        error={<p role="alert">Request failed</p>}
      />,
    );
    expect(screen.getByRole('alert')).toHaveTextContent('Request failed');
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });

  it('uses getRowId for stable row keys', () => {
    render(
      <DataTable
        columns={columns}
        data={rows}
        caption="People table"
        getRowId={(row) => `row-${row.id}`}
      />,
    );
    expect(screen.getAllByRole('row')).toHaveLength(3);
  });
});
