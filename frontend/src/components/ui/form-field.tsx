import { cloneElement, isValidElement, useId, type ReactNode } from 'react';

interface CounterValue {
  current: number;
  max: number;
}

export interface FormFieldProps {
  label: ReactNode;
  htmlFor?: string;
  hint?: ReactNode;
  error?: string | undefined;
  required?: boolean;
  counter?: CounterValue;
  className?: string;
  children: ReactNode;
}

/**
 * Wires a label, hint, error text and optional character counter to one form control.
 * The single child element receives id, aria-describedby and aria-invalid automatically.
 */
export function FormField({
  label,
  htmlFor,
  hint,
  error,
  required = false,
  counter,
  className,
  children,
}: FormFieldProps) {
  const generatedId = useId();
  const inputId = htmlFor ?? generatedId;
  const hintId = hint ? `${inputId}-hint` : undefined;
  const errorId = error ? `${inputId}-error` : undefined;
  const describedBy = [hintId, errorId].filter(Boolean).join(' ') || undefined;

  let control = children;
  if (isValidElement<Record<string, unknown>>(children)) {
    control = cloneElement(children, {
      id: inputId,
      'aria-describedby': describedBy,
      'aria-invalid': error ? true : undefined,
      'aria-required': required || undefined,
    });
  }

  const isOver = counter ? counter.current > counter.max : false;
  const isNear = counter ? !isOver && counter.current > counter.max * 0.9 : false;

  return (
    <div className={className ? `space-y-1.5 ${className}` : 'space-y-1.5'}>
      <div className="flex items-baseline justify-between gap-2">
        <label htmlFor={inputId} className="text-sm font-medium text-text">
          {label}
          {required ? (
            <>
              <span aria-hidden="true" className="text-danger">
                {' '}
                *
              </span>
              <span className="sr-only"> (required)</span>
            </>
          ) : null}
        </label>
        {counter ? (
          <span
            className={
              isOver
                ? 'text-xs tabular-nums text-danger'
                : isNear
                  ? 'text-xs tabular-nums text-warning'
                  : 'text-xs tabular-nums text-text-muted'
            }
          >
            {counter.current}/{counter.max}
          </span>
        ) : null}
      </div>
      {control}
      {hint ? (
        <p id={hintId} className="text-xs text-text-muted">
          {hint}
        </p>
      ) : null}
      {error ? (
        <p id={errorId} className="text-xs font-medium text-danger">
          {error}
        </p>
      ) : null}
    </div>
  );
}
