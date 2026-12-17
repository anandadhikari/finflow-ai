import type { ColumnDef } from '@tanstack/react-table';
import { Link } from 'react-router';

import { CopyButton } from '@/components/common/CopyButton';
import { DateTime } from '@/components/common/DateTime';
import { Money } from '@/components/common/Money';
import { StatusBadge } from '@/components/common/StatusBadge';
import { TRANSACTION_STATUS_META } from '@/lib/constants/enums';
import { shortId } from '@/lib/utils/validation';
import type { TransactionResponse } from '@/features/transactions/types';
import { Link2 } from 'lucide-react';

export function TransactionStatusBadge({ status }: { status: string }) {
  const meta = TRANSACTION_STATUS_META[status as keyof typeof TRANSACTION_STATUS_META] ?? {
    label: status,
    tone: 'neutral' as const,
  };
  return <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>;
}

export function transactionColumns(): ColumnDef<TransactionResponse, unknown>[] {
  return [
    {
      accessorKey: 'transactionRef',
      header: 'Reference',
      cell: ({ row }) => (
        <div className="flex items-center gap-1">
          <Link
            to={`/transactions/${row.original.id}`}
            className="font-medium text-primary underline-offset-2 hover:underline"
          >
            {row.original.transactionRef}
          </Link>
          <CopyButton value={row.original.transactionRef} label="Copy reference" />
        </div>
      ),
    },
    {
      accessorKey: 'customerId',
      header: 'Customer',
      cell: ({ row }) => (
        <span className="inline-flex items-center gap-1 font-mono text-xs">
          <span title={row.original.customerId}>{shortId(row.original.customerId)}</span>
          <CopyButton value={row.original.customerId} label="Copy customer ID" />
        </span>
      ),
    },
    {
      accessorKey: 'amount',
      header: () => <span className="block text-right">Amount</span>,
      cell: ({ row }) => (
        <div className="text-right font-medium">
          <Money value={row.original.amount} currency={row.original.currency} />
        </div>
      ),
    },
    {
      accessorKey: 'paymentMethod',
      header: 'Method',
      cell: ({ row }) => <span className="font-mono text-xs">{row.original.paymentMethod}</span>,
    },
    {
      accessorKey: 'status',
      header: 'Status',
      cell: ({ row }) => <TransactionStatusBadge status={row.original.status} />,
    },
    {
      accessorKey: 'createdAt',
      header: 'Created',
      cell: ({ row }) => <DateTime value={row.original.createdAt} />,
    },
    {
      accessorKey: 'updatedAt',
      header: 'Updated',
      cell: ({ row }) => <DateTime value={row.original.updatedAt} />,
    },
  ];
}

export function TransactionDetailLink({ id }: { id: string }) {
  return (
    <Link
      to={`/transactions/${id}`}
      className="inline-flex items-center gap-1 text-primary underline-offset-2 hover:underline"
    >
      <Link2 aria-hidden="true" className="size-4" />
      Open transaction
    </Link>
  );
}
