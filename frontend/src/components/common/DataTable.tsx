import { flexRender, getCoreRowModel, useReactTable, type ColumnDef } from '@tanstack/react-table';
import type { ReactNode } from 'react';

import { EmptyState } from '@/components/common/EmptyState';
import { Skeleton } from '@/components/ui/skeleton';
import {
  Table,
  TableBody,
  TableCaption,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { cn } from '@/lib/utils/cn';

export interface DataTableProps<TData> {
  columns: ColumnDef<TData, unknown>[];
  data: TData[];
  caption: string;
  isLoading?: boolean | undefined;
  skeletonRows?: number | undefined;
  error?: ReactNode | undefined;
  emptyTitle?: string | undefined;
  emptyDescription?: string | undefined;
  emptyAction?: ReactNode | undefined;
  onRowClick?: ((row: TData) => void) | undefined;
  getRowId?: ((row: TData, index: number) => string) | undefined;
  tableLabel?: string | undefined;
  className?: string | undefined;
}

/**
 * Headless TanStack Table wrapper with real table semantics, an accessible scroll region,
 * loading skeleton rows and empty/error slots. Pagination stays server-side in PaginationBar.
 */
export function DataTable<TData>({
  columns,
  data,
  caption,
  isLoading = false,
  skeletonRows = 5,
  error,
  emptyTitle = 'No results',
  emptyDescription,
  emptyAction,
  onRowClick,
  getRowId,
  tableLabel,
  className,
}: DataTableProps<TData>) {
  // TanStack Table returns non-memoizable functions by design; React Compiler skips this hook.
  // eslint-disable-next-line react-hooks/incompatible-library
  const table = useReactTable({
    data,
    columns,
    getCoreRowModel: getCoreRowModel(),
    ...(getRowId ? { getRowId: (row: TData, index: number) => getRowId(row, index) } : {}),
  });

  if (error && !isLoading) {
    return (
      <div role="region" aria-label={tableLabel ?? caption} className={className}>
        {error}
      </div>
    );
  }

  const rows = table.getRowModel().rows;
  const colSpan = Math.max(1, table.getVisibleLeafColumns().length);
  const showEmpty = !isLoading && rows.length === 0;

  return (
    <div
      role="region"
      aria-label={tableLabel ?? caption}
      // Scrollable region must be focusable so keyboard users can scroll the table (WCAG 2.1.1).
      // eslint-disable-next-line jsx-a11y/no-noninteractive-tabindex
      tabIndex={0}
      aria-busy={isLoading || undefined}
      className={cn(
        // relative keeps absolutely positioned .sr-only labels inside this scroll container.
        'relative overflow-x-auto rounded-lg border border-border bg-surface shadow-[var(--shadow-card)]',
        className,
      )}
    >
      <Table>
        <TableCaption>{caption}</TableCaption>
        <TableHeader>
          {table.getHeaderGroups().map((headerGroup) => (
            <TableRow key={headerGroup.id} className="hover:bg-transparent">
              {headerGroup.headers.map((header) => (
                <TableHead key={header.id}>
                  {header.isPlaceholder
                    ? null
                    : flexRender(header.column.columnDef.header, header.getContext())}
                </TableHead>
              ))}
            </TableRow>
          ))}
        </TableHeader>
        <TableBody>
          {isLoading
            ? Array.from({ length: skeletonRows }, (_, rowIndex) => (
                <TableRow key={`skeleton-${rowIndex}`} className="hover:bg-transparent">
                  {Array.from({ length: colSpan }, (_, cellIndex) => (
                    <TableCell key={`skeleton-${rowIndex}-${cellIndex}`}>
                      <Skeleton className="h-4 w-full" />
                    </TableCell>
                  ))}
                </TableRow>
              ))
            : rows.map((row) => (
                <TableRow
                  key={row.id}
                  onClick={
                    onRowClick
                      ? (event) => {
                          // Clicks on links and buttons inside the row keep their own action.
                          const target = event.target as HTMLElement | null;
                          if (target?.closest('a, button, input, select, textarea, summary'))
                            return;
                          onRowClick(row.original);
                        }
                      : undefined
                  }
                  className={onRowClick ? 'cursor-pointer' : undefined}
                >
                  {row.getVisibleCells().map((cell) => (
                    <TableCell key={cell.id}>
                      {flexRender(cell.column.columnDef.cell, cell.getContext())}
                    </TableCell>
                  ))}
                </TableRow>
              ))}
        </TableBody>
      </Table>
      {showEmpty ? (
        <EmptyState
          title={emptyTitle}
          description={emptyDescription}
          action={emptyAction}
          className="rounded-none border-0 border-t border-dashed"
        />
      ) : null}
    </div>
  );
}
