import { Link } from 'react-router';

import { PageHeader } from '@/components/common/PageHeader';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { KnowledgeSearchCard } from '@/features/ai/components/KnowledgeSearchCard';
import { KnowledgeUploadCard } from '@/features/ai/components/KnowledgeUploadCard';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';
import { hasRole } from '@/lib/auth/roles';
import { useAuthStore } from '@/stores/auth-store';

export default function KnowledgePage() {
  useDocumentTitle('Knowledge');
  const roles = useAuthStore((state) => state.roles);
  const isAdmin = hasRole(roles, 'ADMIN');

  return (
    <>
      <PageHeader
        title="Knowledge"
        description="Search runbooks your role can read. Admins can upload documents."
        actions={
          <Button asChild variant="outline" size="sm">
            <Link to="/ai">AI Assistant</Link>
          </Button>
        }
      />
      <div className="space-y-6">
        <KnowledgeSearchCard />
        {isAdmin ? (
          <KnowledgeUploadCard />
        ) : (
          <Alert tone="info" title="Upload is admin-only">
            Operators can search runbooks. Ask an administrator to upload or update a document. The
            backend also rejects upload requests without the ADMIN role.
          </Alert>
        )}
      </div>
    </>
  );
}
