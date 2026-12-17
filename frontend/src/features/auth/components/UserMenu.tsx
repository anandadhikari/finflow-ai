import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ChevronDown, LogOut, ShieldCheck } from 'lucide-react';
import { useState } from 'react';
import { useNavigate } from 'react-router';
import { toast } from 'sonner';

import { ConfirmDialog } from '@/components/common/ConfirmDialog';
import { DateTime } from '@/components/common/DateTime';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { logoutRequest } from '@/features/auth/api';
import { normalizeApiError } from '@/lib/api/errors';
import { useAuthStore } from '@/stores/auth-store';

export function UserMenu() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const username = useAuthStore((state) => state.username);
  const roles = useAuthStore((state) => state.roles);
  const expiresAt = useAuthStore((state) => state.expiresAt);
  const clearSession = useAuthStore((state) => state.clearSession);
  const [confirmOpen, setConfirmOpen] = useState(false);

  const logoutMutation = useMutation({
    mutationFn: logoutRequest,
    onSettled: (_data, error) => {
      // Local sign-out always succeeds, even when the server cannot revoke the pair (503).
      queryClient.clear();
      try {
        window.localStorage.removeItem('finflow:recent-batches');
        window.localStorage.removeItem('finflow:recent-payment-ids');
      } catch {
        // Storage is optional.
      }
      clearSession();
      navigate('/login', { replace: true });
      if (error) {
        const apiError = normalizeApiError(error);
        toast.warning('Signed out locally', {
          description:
            apiError.status === 503
              ? 'Server revocation could not be confirmed because the session store is unavailable.'
              : `Server sign-out failed: ${apiError.message}`,
        });
      } else {
        toast.success('Signed out');
      }
    },
  });

  const expiryText = expiresAt ? (
    <>
      Access token expires <DateTime value={expiresAt} />
    </>
  ) : (
    'Access token expiry refreshes on the next request'
  );

  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button variant="outline" size="sm" aria-label={`Account menu for ${username ?? 'user'}`}>
            <ShieldCheck aria-hidden="true" />
            <span className="max-w-28 truncate">{username ?? 'Account'}</span>
            <ChevronDown aria-hidden="true" />
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" className="w-64">
          <DropdownMenuLabel>
            <span className="block text-sm font-semibold text-text">{username ?? 'Account'}</span>
            <span className="mt-1 flex flex-wrap gap-1">
              {(roles.length > 0 ? roles : ['NO ROLE']).map((role) => (
                <Badge key={role} tone={role === 'ADMIN' ? 'info' : 'neutral'}>
                  {role}
                </Badge>
              ))}
            </span>
            <span className="mt-2 block text-xs font-normal text-text-muted">{expiryText}</span>
          </DropdownMenuLabel>
          <DropdownMenuSeparator />
          <DropdownMenuItem
            onSelect={(event) => {
              event.preventDefault();
              setConfirmOpen(true);
            }}
          >
            <LogOut aria-hidden="true" className="size-4" />
            Sign out
          </DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>

      <ConfirmDialog
        open={confirmOpen}
        onOpenChange={setConfirmOpen}
        title="Sign out of FinFlow AI?"
        description="This revokes the current token pair on the server and clears this tab's session. Unsaved form input is lost."
        confirmLabel="Sign out"
        onConfirm={async () => {
          await logoutMutation.mutateAsync().catch(() => undefined);
        }}
      />
    </>
  );
}
