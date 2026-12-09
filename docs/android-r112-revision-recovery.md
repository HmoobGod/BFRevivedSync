# R112 observed-revision fence audit

Live V94 stopped before allocating a new AI generation, after the durable roster checkpoint had been saved. This patch treats monotonically advancing Drive revisions as observations, not transaction locks or proof of content. The existing exclusive-writer requirement remains mandatory.

| Fence | Observed-revision behavior |
|---|---|
| Destination and publication planning | Bounded coherent fresh ownership/layout and literal pointer read. Rebuild the planning observation if the revision moves. |
| Cached unchanged publication | Stable pointer observation, receipt and exact ledger/roster/table proof. No revision-only cache admission. |
| Raw ledger scan / append planning | Existing full scan retries; if version moves before any append, re-prove the complete original ledger. Account-only path also re-proves roster when its verified revision differs. No retry of an uncertain append POST. |
| Roster receipt / preflight / expansion | Bounded exact read-only receipt, prior roster, expansion shape/blank tail and source checks. No repeated uncertain projection or expansion POST. |
| Roster readback and durable source | R93 bounded readback and R110 source proof; required checkpoint must be written/read back. |
| Allocation / pending intent | Exact original or fully allocated planned layout. Before allocation, re-prove source ledger, roster and original pointer in stable interval, journal absent. Unexpected/partial layout refuses. One allocation POST; uncertain outcome retained for later exact reconciliation. |
| Stage data / pointer recovery | Existing exact pending/confirmed content proof; a movement after arming but BEFORE sending a write repeats the preflight at most three times, retaining older uncertain intent. No repeated POST in readback. |
| Final pointer / receipt | Full source and all exact table values; bounded stable readback. Local receipt retention is optional after confirmed publication; later sync must re-prove if absent. |

Each bounded proof refuses missing or regressed revisions and does not retry actual mismatches, quota, or arbitrary network failures. Strict legacy/offline protocols retain their stricter revision accounting. The small interval between a preflight and a POST cannot be made atomic with these Google APIs. Revisions can coalesce edits, so a concurrent external writer remains unsupported. No deletion, clearing, or new journal schema is introduced.

Grouped literal history reads are disabled for the remainder of a transport instance after a size-limit or timeout fallback. A malformed response, quota error or content/identity mismatch still fails closed. A safe diagnostic distinguishes timeout from response size limit without logging response bodies. The exact cause of the five live V94 grouped failures remains unknown.

Regression gates: existing 133,588-row Android ledger benchmark adds oversize then repeated scan and a delayed revision with exact parity; 4,079-copy/122-chunk Android stage adapter exercises three additional prewrite/readback revision changes; private Android full sync recovery adds six planned revision changes across separate planning, allocation, metadata, prewrite, data readback and pointer readback, plus old-pointer, layout and source conflict refusal, interrupted allocation restart, and exact no-duplicate ledger assertions. Full live acceptance is still required; the 75-copy full transport test and large synthetic adapter fixture are distinct and do not certify a production-sized end-to-end run.
