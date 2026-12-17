import { Card, CardContent, CardDescription, CardHeader } from '@/components/ui/card';
import { LoginForm } from '@/features/auth/components/LoginForm';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { env } from '@/lib/config/env';

export default function LoginPage() {
  useDocumentTitle('Sign in');

  return (
    <Card>
      <CardHeader>
        <h1 className="text-xl font-semibold leading-7 text-text">Sign in to FinFlow AI</h1>
        <CardDescription>Use your operations account to open the console.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        <LoginForm />
        {env.isDev ? (
          <p className="text-center text-xs text-text-muted">API: {env.apiBaseUrl}</p>
        ) : null}
      </CardContent>
    </Card>
  );
}
