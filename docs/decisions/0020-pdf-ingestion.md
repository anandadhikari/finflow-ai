# 0020 — PDF runbooks are parsed in memory with Apache PDFBox

**Date:** 2026-12-09
**Status:** Accepted

## Context

Operational runbooks are usually distributed as PDFs. The knowledge base accepted only Markdown and plain text,
so an operator had to convert a PDF by hand before it could be retrieved, and `AGENTS.md` rule 6 required the
owner to approve a document-parsing dependency before one was added.

A parser is also a new attack surface: uploaded files are untrusted input.

## Decision

1. Apache PDFBox 3 (Apache-2.0) is the parser. The version is pinned in the parent POM
   (`pdfbox.version`), and only `ai-assistant-service` depends on it.
2. Extraction is in memory (`Loader.loadPDF(byte[])` plus `PDFTextStripper`). The upload is never written to a
   temporary file, so there is no file to leak or clean up.
3. The extracted text goes through the same normalisation, chunking, embedding and role-filtering path as Markdown
   and text. PDF is a source format, not a second ingestion pipeline.
4. A PDF with no extractable text layer (a scan, or an encrypted document that opens without text) is rejected
   with `400`, the same shape as an empty document. Indexing it as empty content would make the document silently
   unsearchable while appearing ingested.
5. A file with a `.pdf` extension that cannot be parsed is also rejected with `400`; it is not stored and no
   embeddings are written.

## Consequences

- The service image grows by the PDFBox and fontbox jars. No external process, service or credential is added.
- Only text-layer PDFs are supported. OCR is deliberately out of scope; a scanned document needs an OCR step
  before upload, and the error message says the text layer is missing.
- Parsing happens on the request thread before the write transaction, consistent with the existing rule that a
  model call (or another slow, failure-prone step) must not hold a database connection.
- There is no page-count or byte limit specific to PDFs yet; the existing upload size limit and the document
  chunk limit bound the work. A very large PDF can still consume heap while being parsed, which is acceptable for
  an administrator-only endpoint on a trusted network but should be revisited if uploads become self-service.
- Two integration tests cover the path: a generated PDF is uploaded, extracted and retrieved by its text; a
  non-PDF payload named `.pdf` is rejected.
