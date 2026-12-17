import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { useNavigate, useSearchParams } from 'react-router';

import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { loginRequest } from '@/features/auth/api';
import { loginSchema, type LoginValues } from '@/features/auth/schemas/login.schema';
import { useCooldown } from '@/hooks/useCooldown';
import { fieldErrorMap, normalizeApiError } from '@/lib/api/errors';
import { retryBootstrapSession } from '@/lib/auth/bootstrap';
import { safeRedirect } from '@/lib/utils/search-params';
import { useAuthStore } from '@/stores/auth-store';

export function LoginForm() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [searchParams] = useSearchParams();
  const setSession = useAuthStore((state) => state.setSession);
  const notice = useAuthStore((state) => state.notice);
  const setNotice = useAuthStore((state) => state.setNotice);
  const [formError, setFormError] = useState<string | null>(null);
  const [retrying, setRetrying] = useState(false);
  const cooldown = useCooldown();

  const fromParam = searchParams.get('from');
  const reason = searchParams.get('reason');
  const showExpired = reason === 'session-expired' || notice === 'expired';
  const showUnavailable = notice === 'unavailable';

  const {
    register,
    handleSubmit,
    setError,
    formState: { errors },
  } = useForm<LoginValues>({
    resolver: zodResolver(loginSchema),
    defaultValues: { username: '', password: '' },
  });

  const loginMutation = useMutation({
    mutationFn: loginRequest,
    onSuccess: (tokens, variables) => {
      queryClient.clear();
      setSession(tokens, variables.username.trim());
      setFormError(null);
      navigate(safeRedirect(fromParam), { replace: true });
    },
    onError: (error) => {
      const apiError = normalizeApiError(error);
      const fields = fieldErrorMap(apiError);
      let mapped = false;
      for (const field of ['username', 'password'] as const) {
        const message = fields[field];
        if (message) {
          setError(field, { type: 'server', message });
          mapped = true;
        }
      }
      if (apiError.status === 401) {
        setFormError(apiError.message || 'Invalid username or password.');
      } else if (apiError.status === 429) {
        cooldown.start(apiError.retryAfterSeconds ?? 60);
        setFormError(apiError.message);
      } else if (!mapped) {
        setFormError(apiError.message);
      }
    },
  });

  async function handleRetryRestore() {
    setRetrying(true);
    setNotice(null);
    try {
      await retryBootstrapSession();
      if (useAuthStore.getState().status === 'authenticated') {
        navigate(safeRedirect(fromParam), { replace: true });
      }
    } finally {
      setRetrying(false);
    }
  }

  const submitting = loginMutation.isPending || cooldown.isCoolingDown;

  return (
    <div className="space-y-4">
      {showExpired ? (
        <Alert tone="warning" title="Your session ended">
          Sign in again to continue. You will return to the page you requested.
        </Alert>
      ) : null}
      {showUnavailable ? (
        <Alert
          tone="warning"
          title="Session store unavailable"
          action={
            <Button
              variant="outline"
              size="sm"
              isLoading={retrying}
              loadingLabel="Retrying…"
              onClick={() => void handleRetryRestore()}
            >
              Retry restore
            </Button>
          }
        >
          The session could not be restored because the service is unavailable. Try again, or sign
          in with your username and password.
        </Alert>
      ) : null}
      {formError ? (
        <Alert tone="danger" title="Sign in failed">
          {formError}
          {cooldown.isCoolingDown ? ` Try again in ${cooldown.remaining} s.` : ''}
        </Alert>
      ) : null}
      <form
        noValidate
        className="space-y-4"
        onSubmit={handleSubmit((values) => {
          setFormError(null);
          loginMutation.mutate(values);
        })}
      >
        <FormField
          label="Username"
          htmlFor="login-username"
          error={errors.username?.message}
          required
        >
          <Input
            id="login-username"
            autoComplete="username"
            placeholder="operator"
            maxLength={100}
            disabled={submitting}
            {...register('username')}
          />
        </FormField>
        <FormField
          label="Password"
          htmlFor="login-password"
          error={errors.password?.message}
          required
        >
          <Input
            id="login-password"
            type="password"
            autoComplete="current-password"
            placeholder="••••••••"
            maxLength={200}
            disabled={submitting}
            {...register('password')}
          />
        </FormField>
        <Button
          type="submit"
          className="w-full"
          isLoading={loginMutation.isPending}
          loadingLabel="Signing in…"
          disabled={submitting}
        >
          {cooldown.isCoolingDown ? `Try again in ${cooldown.remaining} s` : 'Sign in'}
        </Button>
      </form>
      <p className="text-center text-xs text-text-muted">
        Use your operations account. There is no self-registration or password reset in this
        version.
      </p>
    </div>
  );
}
