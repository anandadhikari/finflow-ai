import { useState } from 'react';

import { CopyButton } from '@/components/common/CopyButton';
import { DateTime } from '@/components/common/DateTime';
import { FileUpload } from '@/components/common/FileUpload';
import { SectionCard } from '@/components/common/SectionCard';
import { Alert } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { useKnowledgeUploadMutation } from '@/features/ai/hooks';
import { knowledgeUploadSchema } from '@/features/ai/schemas';
import type { KnowledgeUploadResponse } from '@/features/ai/types';
import { useCooldown } from '@/hooks/useCooldown';
import { fieldErrorMap, normalizeApiError } from '@/lib/api/errors';
import { env } from '@/lib/config/env';

const ROLE_OPTIONS = ['OPERATOR', 'ADMIN'] as const;

/** Admin-only knowledge document upload (PDF, Markdown or plain text). */
export function KnowledgeUploadCard() {
  const mutation = useKnowledgeUploadMutation();
  const cooldown = useCooldown();
  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | undefined>(undefined);
  const [documentType, setDocumentType] = useState('RUNBOOK');
  const [documentName, setDocumentName] = useState('');
  const [roles, setRoles] = useState<string[]>(['OPERATOR', 'ADMIN']);
  const [validationError, setValidationError] = useState<string | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [result, setResult] = useState<KnowledgeUploadResponse | null>(null);

  const submitting = mutation.isPending || cooldown.isCoolingDown;

  function toggleRole(role: string, checked: boolean) {
    setRoles((current) =>
      checked ? Array.from(new Set([...current, role])) : current.filter((value) => value !== role),
    );
  }

  async function submit() {
    setValidationError(null);
    setFormError(null);
    setResult(null);
    const parsed = knowledgeUploadSchema.safeParse({
      documentType,
      documentName,
      roles,
    });
    if (!parsed.success) {
      setValidationError(parsed.error.issues[0]?.message ?? 'Check the upload values.');
      return;
    }
    if (!file) {
      setFileError('Choose a document to upload.');
      return;
    }
    setFileError(undefined);
    const formData = new FormData();
    formData.append('file', file);
    formData.append('documentType', parsed.data.documentType.trim());
    if (parsed.data.documentName.trim() !== '') {
      formData.append('documentName', parsed.data.documentName.trim());
    }
    formData.append('roles', parsed.data.roles.join(','));
    try {
      const response = await mutation.mutateAsync(formData);
      setResult(response);
      setFile(null);
    } catch (error) {
      const apiError = normalizeApiError(error);
      const fields = fieldErrorMap(apiError);
      if (apiError.status === 429) cooldown.start(apiError.retryAfterSeconds ?? 60);
      if (apiError.status === 409) {
        setFormError('A document with this name already exists.');
      } else if (Object.keys(fields).length > 0 && !fields.file) {
        setValidationError(Object.values(fields)[0] ?? apiError.message);
      } else {
        setFormError(apiError.message);
      }
    }
  }

  return (
    <SectionCard
      title="Upload a knowledge document"
      description={`Admin only. Accepts .md, .markdown, .txt or .pdf up to ${env.aiMaxFileMb} MB. Documents can be found by search; an exact duplicate name returns 409.`}
    >
      {formError ? (
        <Alert tone="danger" title="Upload failed" className="mb-4">
          {formError}
          {cooldown.isCoolingDown ? ` Try again in ${cooldown.remaining} s.` : ''}
        </Alert>
      ) : null}
      <form
        noValidate
        className="space-y-4"
        onSubmit={(event) => {
          event.preventDefault();
          void submit();
        }}
      >
        <FileUpload
          accept={['.md', '.markdown', '.txt', '.pdf']}
          maxSizeMb={env.aiMaxFileMb}
          value={file}
          onChange={(next) => {
            setFile(next);
            setFileError(undefined);
          }}
          error={fileError}
          disabled={submitting}
          label="Choose a document or drop it here"
        />
        <div className="grid gap-4 sm:grid-cols-2">
          <FormField
            label="Document type"
            htmlFor="knowledge-doctype"
            hint="Uppercase code. Default RUNBOOK."
          >
            <Input
              id="knowledge-doctype"
              value={documentType}
              disabled={submitting}
              onChange={(event) => setDocumentType(event.target.value)}
            />
          </FormField>
          <FormField
            label="Document name"
            htmlFor="knowledge-name"
            hint="Optional. Defaults to the file name on the backend."
          >
            <Input
              id="knowledge-name"
              value={documentName}
              disabled={submitting}
              onChange={(event) => setDocumentName(event.target.value)}
            />
          </FormField>
        </div>
        <fieldset className="space-y-2">
          <legend className="text-sm font-medium text-text">
            Roles that can read this document
          </legend>
          <div className="flex flex-wrap gap-4">
            {ROLE_OPTIONS.map((role) => (
              <div key={role} className="flex items-center gap-2">
                <Checkbox
                  id={`knowledge-role-${role}`}
                  checked={roles.includes(role)}
                  disabled={submitting}
                  onCheckedChange={(checked) => toggleRole(role, checked === true)}
                />
                <Label htmlFor={`knowledge-role-${role}`}>{role}</Label>
              </div>
            ))}
          </div>
        </fieldset>
        {validationError ? (
          <Alert tone="danger" title="Check the upload form">
            {validationError}
          </Alert>
        ) : null}
        <Button
          type="submit"
          isLoading={mutation.isPending}
          loadingLabel="Uploading…"
          disabled={submitting}
        >
          {cooldown.isCoolingDown ? `Try again in ${cooldown.remaining} s` : 'Upload document'}
        </Button>
      </form>

      {result ? (
        <div
          className="mt-5 space-y-2 rounded-lg border border-border bg-surface-muted p-4"
          role="status"
        >
          <Alert tone="success" title="Document uploaded">
            It can now be found by knowledge search (within its allowed roles).
          </Alert>
          <dl className="grid gap-3 text-sm sm:grid-cols-2">
            <div>
              <dt className="text-xs text-text-muted">Document name</dt>
              <dd className="break-words font-medium">{result.documentName}</dd>
            </div>
            <div>
              <dt className="text-xs text-text-muted">Document type</dt>
              <dd>{result.documentType}</dd>
            </div>
            <div>
              <dt className="text-xs text-text-muted">Allowed roles</dt>
              <dd>{result.allowedRoles.join(', ') || '—'}</dd>
            </div>
            <div>
              <dt className="text-xs text-text-muted">Chunks / characters</dt>
              <dd className="tabular-nums">
                {result.chunks} / {result.characters}
              </dd>
            </div>
            <div>
              <dt className="text-xs text-text-muted">Created</dt>
              <dd>
                <DateTime value={result.createdAt} />
              </dd>
            </div>
            <div>
              <dt className="text-xs text-text-muted">Document ID</dt>
              <dd className="flex items-center gap-1 font-mono text-xs">
                {result.documentId}
                <CopyButton value={result.documentId} label="Copy document ID" />
              </dd>
            </div>
          </dl>
        </div>
      ) : null}
    </SectionCard>
  );
}
