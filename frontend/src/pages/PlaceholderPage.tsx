import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { useDocumentTitle } from '@/hooks/useDocumentTitle';

export interface PlaceholderPageProps {
  title: string;
  description: string;
}

/** Route placeholder used until feature pages arrive in M4/M5. It shows no fake data. */
export default function PlaceholderPage({ title, description }: PlaceholderPageProps) {
  useDocumentTitle(title);
  return (
    <>
      <PageHeader title={title} description={description} />
      <SectionCard
        title="Planned page"
        description="This placeholder confirms routing, layout and navigation."
      >
        <p className="max-w-2xl text-sm text-text-muted">
          The real screen arrives in M5 after the M4 authentication and API foundation. This page
          shows no sample data, metrics or actions.
        </p>
      </SectionCard>
    </>
  );
}
