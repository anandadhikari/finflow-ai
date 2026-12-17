import { Link } from 'react-router';

import { EmptyState } from '@/components/common/EmptyState';
import { PageHeader } from '@/components/common/PageHeader';
import { Button } from '@/components/ui/button';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';

export default function NotFoundPage() {
  useDocumentTitle('Page not found');

  return (
    <>
      <PageHeader
        title="Page not found"
        description="The page does not exist or the link is out of date."
        actions={
          <Button asChild variant="outline" size="sm">
            <Link to="/dashboard">Back to dashboard</Link>
          </Button>
        }
      />
      <EmptyState
        title="Nothing here"
        description="Check the address, or use the navigation to open a known page."
      />
    </>
  );
}
