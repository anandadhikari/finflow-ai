import { ChevronLeft, ChevronRight } from 'lucide-react';
import { useId } from 'react';

import { Button } from '@/components/ui/button';
import { cn } from '@/lib/utils/cn';

export interface PaginationBarProps {
  page: number;
  totalPages: number;
  totalElements: number;
  size: number;
  onPageChange: (page: number) => void;
  onSizeChange?: ((size: number) => void) | undefined;
  pageSizeOptions?: readonly number[] | undefined;
  itemLabel?: string | undefined;
  className?: string | undefined;
}

export function PaginationBar({
  page,
  totalPages,
  totalElements,
  size,
  onPageChange,
  onSizeChange,
  pageSizeOptions = [20, 50, 100],
  itemLabel = 'results',
  className,
}: PaginationBarProps) {
  const sizeId = useId();
  const safeTotalPages = Math.max(1, totalPages);
  const currentPage = Math.min(Math.max(0, page), safeTotalPages - 1);
  const isFirst = currentPage <= 0;
  const isLast = currentPage >= safeTotalPages - 1;

  return (
    <div
      className={cn(
        'flex flex-col gap-3 border-t border-border px-4 py-3 text-sm sm:flex-row sm:items-center sm:justify-between',
        className,
      )}
    >
      <p className="text-text-muted" aria-live="polite">
        {totalElements} {itemLabel}
      </p>
      <div className="flex flex-wrap items-center gap-3">
        {onSizeChange ? (
          <div className="flex items-center gap-2">
            <label htmlFor={sizeId} className="text-xs text-text-muted">
              Rows per page
            </label>
            <select
              id={sizeId}
              value={size}
              onChange={(event) => onSizeChange(Number(event.target.value))}
              className="h-8 rounded-sm border border-border bg-surface px-2 text-sm text-text"
            >
              {pageSizeOptions.map((option) => (
                <option key={option} value={option}>
                  {option}
                </option>
              ))}
            </select>
          </div>
        ) : null}
        <div className="flex items-center gap-2">
          <Button
            variant="outline"
            size="sm"
            disabled={isFirst}
            aria-label="Previous page"
            onClick={() => onPageChange(currentPage - 1)}
          >
            <ChevronLeft aria-hidden="true" />
            Previous
          </Button>
          <span className="whitespace-nowrap text-text-muted">
            Page {currentPage + 1} of {safeTotalPages}
          </span>
          <Button
            variant="outline"
            size="sm"
            disabled={isLast}
            aria-label="Next page"
            onClick={() => onPageChange(currentPage + 1)}
          >
            Next
            <ChevronRight aria-hidden="true" />
          </Button>
        </div>
      </div>
    </div>
  );
}
