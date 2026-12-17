import { Check, Copy } from 'lucide-react';
import { toast } from 'sonner';

import { Button } from '@/components/ui/button';
import { useCopyToClipboard } from '@/hooks/useCopyToClipboard';
import { cn } from '@/lib/utils/cn';

export interface CopyButtonProps {
  value: string;
  label?: string | undefined;
  copiedMessage?: string | undefined;
  className?: string | undefined;
}

export function CopyButton({
  value,
  label = 'Copy',
  copiedMessage = 'Copied to clipboard',
  className,
}: CopyButtonProps) {
  const { copied, copy } = useCopyToClipboard();

  async function handleCopy() {
    const ok = await copy(value);
    if (ok) toast.success(copiedMessage);
    else toast.error('Copy failed. Select the text and copy it manually.');
  }

  return (
    <span className={cn('inline-flex items-center gap-1', className)}>
      <Button
        type="button"
        variant="ghost"
        size="icon"
        className="size-8 shrink-0"
        aria-label={label}
        title={label}
        onClick={() => void handleCopy()}
      >
        {copied ? (
          <Check className="text-success" aria-hidden="true" />
        ) : (
          <Copy aria-hidden="true" />
        )}
      </Button>
      <span role="status" aria-live="polite" className="sr-only">
        {copied ? 'Copied' : ''}
      </span>
    </span>
  );
}
