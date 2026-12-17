import { Link } from 'react-router';

import { ForbiddenState } from '@/components/common/ForbiddenState';
import { PageHeader } from '@/components/common/PageHeader';
import { Button } from '@/components/ui/button';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';

export default function ForbiddenPage() {
  useDocumentTitle('Access denied');

  return (
    <>
      <PageHeader
        title="You do not have access"
        description="This route needs a role your account does not have."
        actions={
          <Button asChild variant="outline" size="sm">
            <Link to="/dashboard">Back to dashboard</Link>
          </Button>
        }
      />
      <ForbiddenState
        title="Admin role required"
        description="Operators cannot open admin operations. Ask an administrator if you need access. The backend checks your role on every request."
      />
    </>
  );
}
