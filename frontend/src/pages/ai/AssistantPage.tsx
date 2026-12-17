import { Link } from 'react-router';

import { PageHeader } from '@/components/common/PageHeader';
import { Button } from '@/components/ui/button';
import { KnowledgeSearchCard } from '@/features/ai/components/KnowledgeSearchCard';
import { QuestionPanel } from '@/features/ai/components/QuestionPanel';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';

export default function AssistantPage() {
  useDocumentTitle('AI Assistant');

  return (
    <>
      <PageHeader
        title="AI Assistant"
        description="Advisory only — Java facts are authoritative."
        actions={
          <Button asChild variant="outline" size="sm">
            <Link to="/ai/knowledge">Knowledge documents</Link>
          </Button>
        }
      />
      <div className="grid gap-6 xl:grid-cols-2">
        <QuestionPanel />
        <KnowledgeSearchCard />
      </div>
    </>
  );
}
