#!/usr/bin/env node
// Reconciliation batch benchmark.
//
// Uploads a generated settlement file, then times the synchronous matching run. Every generated row has no
// matching internal transaction, so the workload is deliberately exception-heavy (one MISSING_INTERNAL result
// and one exception per row). That is a real workload, but it is not a representative match rate.
//
//   JWT=<operator token> BASE_URL=http://localhost:8083 ROWS=5000 \
//     bun scripts/load-testing/reconciliation-benchmark.mjs
//
// Writes only measured numbers to stdout; nothing here is a claimed benchmark until it has been run and the
// output is recorded in docs/performance/.

const baseUrl = (process.env.BASE_URL || "http://localhost:8083").replace(/\/+$/, "");
const token = process.env.JWT;
const rows = Number(process.env.ROWS || 5000);
const businessDate = process.env.BUSINESS_DATE || new Date().toISOString().slice(0, 10);
const source = process.env.SOURCE || "BENCH_CSV";

if (!token) {
  console.error("JWT is required (an OPERATOR bearer token from POST /api/v1/auth/token)");
  process.exit(2);
}
if (!Number.isInteger(rows) || rows < 1) {
  console.error("ROWS must be a positive integer");
  process.exit(2);
}

const runId = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
const reference = (index) => `BENCH-${runId}-${index}`;

const lines = ["external_reference,transaction_reference,amount,currency,settlement_status"];
for (let index = 0; index < rows; index++) {
  lines.push(`${reference(index)},TXN-${reference(index)},100.00,INR,SETTLED`);
}
const csv = `${lines.join("\n")}\n`;

const form = new FormData();
form.append("file", new Blob([csv], { type: "text/csv" }), `bench-${rows}.csv`);
form.append("source", source);
form.append("businessDate", businessDate);

const headers = { Authorization: `Bearer ${token}` };

const uploadStarted = performance.now();
const uploadResponse = await fetch(`${baseUrl}/api/v1/settlements/upload`, {
  method: "POST",
  headers,
  body: form,
});
const uploadBody = await uploadResponse.json().catch(() => ({}));
const uploadMs = performance.now() - uploadStarted;

if (!uploadResponse.ok) {
  console.error(`upload failed: ${uploadResponse.status} ${JSON.stringify(uploadBody)}`);
  process.exit(1);
}
if (uploadBody.totalRecords !== rows) {
  console.error(`upload stored ${uploadBody.totalRecords} of ${rows} rows`);
  process.exit(1);
}

const runStarted = performance.now();
const runResponse = await fetch(`${baseUrl}/api/v1/reconciliation/run`, {
  method: "POST",
  headers: { ...headers, "Content-Type": "application/json" },
  body: JSON.stringify({ batchId: uploadBody.id }),
});
const runBody = await runResponse.json().catch(() => ({}));
const runMs = performance.now() - runStarted;

if (!runResponse.ok) {
  console.error(`run failed: ${runResponse.status} ${JSON.stringify(runBody)}`);
  process.exit(1);
}

const runSeconds = runMs / 1000;
console.log(JSON.stringify({
  batchId: uploadBody.id,
  rows,
  workload: "all rows unmatched (MISSING_INTERNAL)",
  uploadMs: Math.round(uploadMs),
  runMs: Math.round(runMs),
  runRowsPerSecond: Math.round(rows / runSeconds),
  summary: runBody,
}, null, 2));
