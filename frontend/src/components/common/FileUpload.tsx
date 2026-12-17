import { Upload, X } from 'lucide-react';
import { useId, useRef, useState, type DragEvent } from 'react';

import { Button } from '@/components/ui/button';
import { cn } from '@/lib/utils/cn';
import { formatBytes } from '@/lib/utils/format';

export interface FileUploadProps {
  accept: readonly string[];
  maxSizeMb: number;
  value?: File | null | undefined;
  onChange: (file: File | null) => void;
  label?: string | undefined;
  hint?: string | undefined;
  error?: string | undefined;
  disabled?: boolean | undefined;
  className?: string | undefined;
}

/** File picker with drag-and-drop and client-side type/size hints (server remains the authority). */
export function FileUpload({
  accept,
  maxSizeMb,
  value,
  onChange,
  label = 'Choose a file or drop it here',
  hint,
  error,
  disabled = false,
  className,
}: FileUploadProps) {
  const inputId = useId();
  const inputRef = useRef<HTMLInputElement>(null);
  const [localError, setLocalError] = useState<string | null>(null);

  const shownError = error ?? localError ?? undefined;
  const errorId = `${inputId}-error`;
  const hintId = hint ? `${inputId}-hint` : undefined;

  function acceptFile(file: File): void {
    const lowerName = file.name.toLowerCase();
    const allowed = accept.some((extension) => lowerName.endsWith(extension.toLowerCase()));
    if (!allowed) {
      setLocalError(`File type not allowed. Use: ${accept.join(', ')}.`);
      onChange(null);
      return;
    }
    if (file.size > maxSizeMb * 1024 * 1024) {
      setLocalError(`File must be ${maxSizeMb} MB or smaller.`);
      onChange(null);
      return;
    }
    setLocalError(null);
    onChange(file);
  }

  function handleInputChange(): void {
    const file = inputRef.current?.files?.[0];
    if (file) acceptFile(file);
  }

  function handleDrop(event: DragEvent<HTMLDivElement>): void {
    event.preventDefault();
    if (disabled) return;
    const file = event.dataTransfer.files[0];
    if (file) acceptFile(file);
  }

  function handleClear(): void {
    if (inputRef.current) inputRef.current.value = '';
    setLocalError(null);
    onChange(null);
  }

  return (
    <div className={cn('space-y-2', className)}>
      <div
        onDragOver={(event) => event.preventDefault()}
        onDrop={handleDrop}
        className={cn(
          'rounded-lg border border-dashed border-border bg-surface-muted/50 p-4',
          shownError ? 'border-danger' : undefined,
        )}
      >
        <input
          ref={inputRef}
          id={inputId}
          type="file"
          accept={accept.join(',')}
          className="sr-only"
          disabled={disabled}
          aria-describedby={
            [hintId, shownError ? errorId : undefined].filter(Boolean).join(' ') || undefined
          }
          aria-invalid={shownError ? true : undefined}
          onChange={handleInputChange}
        />
        <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
          <label
            htmlFor={inputId}
            className="inline-flex cursor-pointer items-center justify-center gap-2 rounded-sm border border-border bg-surface px-3 py-2 text-sm font-medium text-text hover:bg-surface-muted focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-focus"
          >
            <Upload className="size-4" aria-hidden="true" />
            {label}
          </label>
          <p className="text-xs text-text-muted">
            {accept.join(', ')} · up to {maxSizeMb} MB
          </p>
        </div>
        {value ? (
          <div className="mt-3 flex flex-wrap items-center gap-2 rounded-sm border border-border bg-surface px-3 py-2 text-sm">
            <span className="min-w-0 flex-1 break-all font-medium text-text">{value.name}</span>
            <span className="text-xs text-text-muted">{formatBytes(value.size)}</span>
            <Button
              variant="ghost"
              size="icon"
              className="size-8"
              aria-label={`Remove ${value.name}`}
              disabled={disabled}
              onClick={handleClear}
            >
              <X aria-hidden="true" />
            </Button>
          </div>
        ) : null}
      </div>
      {hint ? (
        <p id={hintId} className="text-xs text-text-muted">
          {hint}
        </p>
      ) : null}
      {shownError ? (
        <p id={errorId} role="alert" className="text-xs font-medium text-danger">
          {shownError}
        </p>
      ) : null}
    </div>
  );
}
