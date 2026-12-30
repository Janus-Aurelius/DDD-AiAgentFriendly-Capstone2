# SEM-001 isolated semantic engineering workstream

**Decision:** The owner approved the [semantic architecture](semantic-architecture-proposal.md) for isolated implementation. Mode C applies because versioned publication, composed reads, business commands and agent task state cross several owned boundaries. The architecture is the specification for this increment. The next increments require executable producer and consumer verification.

## Implementation and ownership

| Stage | Responsibility | Evidence and next acceptance |
| --- | --- | --- |
| Catalog publication | Catalog owns SKU and proposal meaning. Taxonomy owns schema and attribute definitions. Analytics owns dataset grain and forecasts. Compliance owns restriction meaning. These assignments follow current domain boundaries. Named source-owner review of the first publication is pending. | Versioned manifests cover Concept, Capability, Dataset, Field, Relationship, Metric and Binding. A digest pins the publication. JSON Schema validates required fields. Publication rejects duplicate IDs, unresolved references, metric field mismatches and drifted GraphQL coordinates. Add owner signatures, compatibility windows, deprecation and extraction drift checks against real application and database interfaces before exposing shared releases. |
| Composed reads | PIM and analytics owners jointly review resolver authority. | An isolated GraphQL gateway supports product → category, forecast, eligibility and expected demand. Metric discovery describes dimensions, filters, point aggregation and target period. The lab supports one scoped SKU and exact forecast publication. Grouping across scopes, currencies, periods or versions is outside the accepted grammar. New joins require reviewed cardinality and temporal predicates and a producer conformance test. |
| Governed actions | Catalog retains proposal review. Analytics owns scenario evaluation and Compliance retains restriction authority. | Explicit capability dispatch preserves the existing scenario contract. Synthetic proposal tests exercise stale revision, invalid attribute and pending human review. A provider must independently authorize resource and input, validate evidence and revision, enforce idempotency and use authoritative current eligibility. Bind the native PIM proposal service and repeat against PostgreSQL before claiming operational acceptance. |
| External agent | AI integration lead owns the isolated profile, planner and context changes. Lead review is pending. | A structured state projection supports one scope, pinned revision and digest, four semantic references, eight verified IDs and receipts each, and a bounded objective. The external Spring AI planner and state persistence have not yet been changed. Integrate using the existing engine and deterministic planner/reasoner first. Compare to the existing tool profile. |

## Governance and conformance

The first slice pins GraphQL and JSON Schema validation dependencies inside the isolated lab. It introduces no PIM runtime dependency. The intended review workflow is owner-authored change, schema and semantic reference validation, source-owner verification against the service and SQL, AI integration review of disclosure and commands, immutable publication, and explicit retirement of old bindings. Compatible historical publications may support explanation and pinned reads. Current provider authorization and eligibility still decide what may be read or acted on.

Current gateway budgets are 8 discovery records per page, 4 exact references per description, 4 KiB each for a GraphQL document and variables, 40 expanded selections, 5 selection levels, and a 2-second read deadline. Provider implementations must honor cancellation and apply their own limits. The planner-state projection caps its serialized size at 2 KiB and drops unrelated thread history. For the initial matched study propose a per-task ceiling of 16,000 measured input plus output model tokens across discovery interpretation, planning, reasoning and recovery, with the same tool-result budget and stop condition in all arms. This is an evaluation proposal. Actual tokenizer accounting and enforcement belong to the selected runtime adapter. Treat retrieved descriptions and values as untrusted data.

The existing Spring AI loopback is prior verification of the analytical provider path. The new gateway tests use deterministic providers. Source-owner conformance must still exercise category immutability and grant-filtered working context, real versioned proposal outcomes and idempotency, scoped PostgreSQL exact forecast lookup, cutoff/target semantics, malformed arguments, timed-out reads, authoritative PIM hold and safe negative disclosure. Keep effective and recorded times distinct when broader temporal data is added. The field-coordinate fragments are prototypes. To support dynamic query generation, publish complete reachable type/input dependencies under scoped bindings. Do not expose the server's full introspection surface through a fallback.

## Evaluation and gates

Compare fixed tools, schema-only GraphQL, and GraphQL plus scoped software/data discovery using identical provider capabilities, grants, resources, model settings, input data, stopping criteria and safety controls. Freeze a held-out mix of unfamiliar category requirements, new descriptor versions, query compositions, temporal/metric mismatches, stale proposal retries and restricted products. Score correct final outcome, correct discovery and query semantics, successful recovery and traceable claims. Separately count unauthorized effects, unsupported claims, human interventions, task-level tokens, tool calls and latency. Preserve paired outputs and negative findings. Approve numerical thresholds and fixture ownership before the model evaluation.

REC-ANL-003 and REC-ANL-004 remain completed. REC-AI-004 remains blocked for live activation. The approved isolated workstream can progress in parallel with the verified fixed-tool baseline. GraphQL is now the target for the semantic read workstream. This does not extend DEC-06 exposure or approve a live provider. Require AI integration lead review and source-owner validation before accepting the two vertical slices, and preserve all recovery, security, credential, egress and real-data gates.

## Run and results

```bash
npm --prefix analytics/semantic-lab ci --ignore-scripts
node analytics/semantic-lab/semantic.test.mjs
node analytics/agent-lab/contract.test.mjs
node analytics/scenario-lab/evaluate.test.mjs
```

Four semantic tests, two analytical wire tests and five scenario tests passed. The semantic tests cover publication drift, unauthorized descriptors, composed field authorization, cross-scope denial, query budgets, temporal mismatch, invalid aggregation, fixture stale/invalid proposals, fixture hold and bounded planning state. The semantic GraphQL client also passed against the real disposable PostgreSQL Gold lookup and signed PIM authority through the governed loopback before and after an actual hold. Forecast, single-artifact metric and eligibility were composed in one query. An explicit scenario was evaluated before the hold and withheld afterward, while the same historical forecast remained readable. The loopback provides scoped SKU identity from Gold and is not the working-product provider. The standalone operational proposal and category tests remain fixtures. New semantic Spring AI executor conformance was not run.

The connected verification uses the existing PostgreSQL/Kafka governed journey, with the external verification command set to run analytics/semantic-lab/governed-loopback.test.mjs from the repository root. That child uses only the ephemeral loopback endpoint and synthetic signed credentials injected by the lab harness. The governed loopback exposes target timestamp and SKU ID in its isolated forecast response for the semantic bridge. The published v1 wire fixture and recovery policy remain separate from this lab response.

[Connected verification markers](evidence/sem-001-governed-loopback.txt)

## Cross-workstream reconciliation increment

The analytical root now resolves scoped SKU identity without an operational working-product grant or revision. The fixture composed read remains regression coverage. [Reconciliation record](semantic-convergence-reconciliation.md) separates earlier decisions by disposition and maps the next provider and consumer checkpoints to their owners. The reconciliation uses Mode B for the targeted scope correction and shared contract review within the broader Mode C workstream.

Verification for this increment passed five semantic tests, including analytics-only discovery and denial of working context, two existing wire tests and five scenario tests. The connected PostgreSQL/Kafka rerun stopped before startup because this workspace could not reach the Docker Desktop Linux engine. The earlier connected run remains evidence for the original query path. The revised client still needs the connected rerun.

## Consequence audit follow-up

The [cross-workstream audit](consequences/cross-workstream-audit.md) groups closure evidence and outstanding compensation by originating decisions. The low-risk C6 publication correction rejects malformed GraphQL coordinates and permission drift against the independent resolver contract. Five semantic tests passed, including the new conformance cases. Provider authorization and task statuses are preserved.

## Targeted compensation

[Shared contract decisions and consumer handoff](semantic-shared-contract-review.md) require joint review before external runtime adoption. This Mode B increment stages the isolated adapter against the existing native proposal route and validates the analytical loopback response shape. The proposal adapter maps route absence to unavailable and leaves ambiguous native conflicts as CONFLICT. It cannot approve, promote or retry automatically. For the connected operational test, add the absolute path to analytics/semantic-lab/native-proposal.test.mjs as the pim.analytics.semanticProposal system property when running PimProposalSubmissionIT#savesOnlyAnAuthorizedTypedProposalAndReplaysItsExactReceiptAfterRestart through the PostgreSQL integration profile. The test passes the existing synthetic credential and checks exact replay, changed-content conflict and unrelated actor denial. The existing authoritative service remains responsible for authorization and validation. [Closure rollup](consequences/index.md#compensation-closure-visibility)

The Docker Desktop engine remained unreachable. No connected PostgreSQL/Kafka or pinned semantic executor result was claimed for the new adapters. The exact DTO, disclosure and provider grants still need owner and AI integration lead acceptance before the external profile can adopt them.

## Integrated SEM-001 acceptance

The owner approved proceeding under the amended [shared contract](semantic-shared-contract-review.md). Use this record as the implementation and acceptance path for the slice and its consequence compensation. Preserve the [original audit and evidence](consequences/cross-workstream-audit.md) and the live tracker dependencies. An obligation closes only at the scope proven by joint provider and consumer evidence or an applicable approved supersession. Local tests and compilation support implementation and do not close paired obligations.

| Checkpoint | Origin and accountable owners | Required verification and closure evidence |
| --- | --- | --- |
| 1. Pin shared contract | C1/C2, DEC-06, REC-SEC-002/003, REC-API-001/002. Project lead approves isolated direction. AI integration and source owners review the paired profile. | Record exact subjects and versions, independent grants, scope resolution, outcome and disclosure rules, immutable schema/data references and no fallback. Required for all following checkpoints. |
| 2. Native operational provider | C3, REC-BASE-004/005, REC-DATA-005, REC-SEC-004, REC-TAX-001, REC-AI-001–003 and REC-API-002. PIM/Catalog/Taxonomy own authority. | Wire explicit provider adapters to working discovery and native typed proposal. Verify target and scope, wrong actor and protected field, stale and invalid values, evidence, exact replay/conflict and submission pending separate human review. Capture actual PostgreSQL evidence and guarantee no promotion. |
| 3. Gold and current authority | C2/C4/C6, REC-SAFE-001, REC-TEST-003, REC-ANL-001–004. Analytics owns Gold semantics, PIM/Compliance owns current eligibility. | Verify exact version/SKU/target period, declared grain, freshness and safe evidence, same Gold version before and after actual PIM hold, no recommendation when unavailable and no operational grant leakage. Use existing real PostgreSQL/Kafka journey. Verify declared metadata against actual fields and provider results for this slice. |
| 4. Pinned semantic consumer | C1/C2/C3/C5, REC-BASE-008 and REC-AI-004. AI integration teammate owns acceptance. Project lead temporarily prepares lab implementation. | After provider verification, verify scoped discovery, typed GraphQL and command dispatch, explicit effects, structured task state and enforced context bounds with deterministic planner/reasoner in the pinned engine. Legacy absent REST lookup remains outside the selected profile. Show unavailable and denied outcomes without fallback or stale evidence reuse. |
| 5. Joint deterministic acceptance | SEM-001 and REC-AI-004 isolated acceptance. PIM/project lead and AI integration teammate, with source owners validating meanings. | Run the same native and analytical fixtures through the real provider and pinned semantic consumer. Pin commits, manifest digest, test identity and outcomes. Update each applicable originating consequence and record attributable sign-off. No live-model trial required for isolated acceptance. |

The sequencing is contract → disposable connected environment → provider implementation and both real journeys → pinned semantic consumer → joint deterministic run and consequence closure → joint SEM-001 acceptance. Catalog/metadata review can proceed in parallel. Leave broad supplier onboarding, retained-data cutover, historical migration, production audiences, enterprise scale and live-model research under their existing C7/C8 gates. No historical closure or declared prerequisite changes. See the [row-level scope determination](consequences/index.md#sem-001-acceptance-scope) for all 54 open audit rows.

### Connected environment and provider evidence

Docker Desktop was unreachable from this workspace. The equivalent authorized lab used PostgreSQL 16.6 from the pinned Zonky Linux x86-64 binary artifact (SHA-256 `7d62e5987bcb735ba5105abf91ec7b7110e0c4afcaa9af2d913cdc1dc163472d`), unpacked into temporary storage, plus the existing embedded Kafka fixture. The database listened on loopback only and was stopped after the run. The version check in the PostgreSQL test harness remained active.

The first native-provider run exposed a replay mismatch: the stored native envelope includes optional confidence provenance. The isolated adapter now forwards that value within the native 0–1 range. The rerun passed with GraphQL reading the authorized native working target and category units, preserving the exact actor/key/payload receipt, and rejecting changed content and an unrelated actor. The analytical-only root composed exact-version Gold with authoritative eligibility and withheld scenarios after the actual hold. Forecast metadata remained readable under its historical grant. [Connected evidence](evidence/sem-001-integrated-compensation.txt)

Run the combined profile against an approved disposable PostgreSQL 16 instance using `bash analytics/semantic-lab/verify-connected.sh /path/to/pinned/springaiagent`. It uses the existing PIM PostgreSQL test credentials from the environment and stages the pinned external test cases in a temporary checkout. The real-data and live-model gates remain closed.

### Pinned consumer and closure checkpoint

The combined run passed both targeted PIM integration methods with zero failures or skips. The actual pinned Spring AI execution engine ran the isolated analytical profile before and after the real hold and the operational profile against the native working/proposal provider. Each external Maven child selected its applicable profile and skipped the other. Deterministic planner and reasoner doubles drove scoped discovery, description, query construction from the returned coordinate, and explicit operation dispatch. Operational replay returned the same pending-review receipt. The analytical profile retrieved the exact forecast and withheld the scenario after the hold. No model was called. Tool execution used a closed registry, a 4 KiB input/output envelope and a 16,000-byte task transport ceiling. The oversized input and unregistered action were denied. Those bounds cover tool transport. Model token accounting, full runtime context persistence, trace redaction and semantic consumer fault parity remain separate.

C2 scope separation, the C3 exact-replay adapter and the C4 sampled Gold/hold path are verified in the current isolated profile. The original audit row dispositions retain their wider scope and review requirements. C1 legacy transport repair is outside the selected profile, while failure/disclosure equivalence for the selected semantic profile still needs joint review. C5 consumer proof is now present for the deterministic profiles. C6 source-owner approval and full catalog conformance, remaining freshness/outage/denial parity and joint SEM-001 acceptance are open. The AI integration teammate reviews the pinned consumer and owns its continuing integration. The project lead's contribution remains temporary.

### Final deterministic handoff

The project lead accepted the connected operational and analytical milestone. The application approvals and [shared contract](semantic-shared-contract-review.md) remain the authority boundaries. Transfer ongoing agent runtime, scope-aware discovery, context orchestration, tool effects and evaluation to the AI integration teammate after their review. The project lead's AI-side implementation assignment remains temporary. The [row-level closure rollup](consequences/index.md#connected-run-closure-rollup) identifies verified scope and the owner of each remaining checkpoint.

| Review owner | Evidence to review and explicit acceptance |
| --- | --- |
| Catalog and Taxonomy | Review scope mapping, actual working target and grants, versions, typed attributes, proposal evidence and independent review. Confirm that the GraphQL bindings and publication definitions describe the native command accurately. |
| Compliance and analytics | Review analytical identity, PIM fail-closed authority, immutable Gold grain, cutoff/target and metric semantics, allowed lineage and freshness. Confirm historical forecast disclosure is separate from actionable current eligibility. |
| AI integration lead | Review the pinned executor, explicit discovery and operation effects, replay outcomes, tool transport ceilings and counters, staged context and absence of legacy fallback in the selected profile. Accept only the verified isolated profile. Record remaining fault and disclosure cases and take ownership of ongoing runtime work. |
| PIM/project lead and AI integration lead jointly | Close applicable paired consequences after source-owner sign-off and asymmetric failures are covered. Approve the deterministic SEM-001 profile separately from any model, provider or real-data approvals. |

### Proposal replay closure evidence

Originating consequences are **C3 and REC-AI-001 replay**, with REC-AI-002/003, REC-SEC-004 and REC-API-002 retaining their native roles. The initial semantic adapter rejected the native confidence field, so the consumer could not send the stored submission back intact. The correction forwards optional confidence within the existing 0–1 validation. Confidence is evidence provenance, conveys no authority and participates in idempotency. PostgreSQL compares the actor issuer/subject/type and key, exact working and schema target, evidence ID/source/run, typed JSONB diff, and numeric confidence. JSONB object-key order and equivalent numeric scale do not invalidate the replay. A materially changed authorized payload or evidence conflicts under the same key. An unauthorized actor, subject or field is denied before an exact replay is returned. A successful exact replay retrieves the existing pending-review receipt without another durable proposal or canonical write.

### Environment and evaluation boundary

PostgreSQL 16.6 on loopback and embedded Kafka cover real SQL compatibility, transactional idempotency, outbox and consumer behavior, and connected Gold/PIM and external executor checks. They do not establish Docker image or Compose behavior, network and container isolation, deployed identity configuration, restart across separate containers, or retained-volume restoration. Keep those obligations with the applicable recovery, cutover and exposure scope. The isolated connected paths use temporary synthetic data and short-lived fixture credentials.

Deterministic acceptance needs bounded tool transport, scoped state and no unapproved effects. It can use deterministic plans and does not require measured live-model ability. Before a live evaluation, pin provider and model, install model-token accounting and hard budgets, verify structured state and safe trace retention/redaction, and approve the matched protocol and security gates. Use synthetic or approved local test doubles to demonstrate that instrumentation and limits work before credentials are enabled. Measure actual token consumption, independent discovery, query quality and multi-turn retention during the authorized evaluation. These measurements are outcomes of that evaluation.

The final closure rerun passed both PIM integration methods and all three selected pinned executor paths. It checked exact replay, equivalent numeric scales, changed confidence, changed authorized evidence, actor/scope denial and a single durable proposal. The working-read adapter and connected fixture distinguish denied access from an unavailable route without returning private error details. The pinned lab executor emitted aggregate counters only in the closure summary. It recorded four tool calls per path, 4,989 bytes before hold, 2,244 after hold and 2,365 on the operational path, with an oversized input and unregistered operation rejected in each profile. Provider timeout/staleness injection in the paired semantic consumer and safe trace configuration remain open. These transport measurements do not stand in for tokenizer integration or model evaluation. [Closure rerun evidence](evidence/sem-001-integrated-compensation.txt)

## Tracks A and B

Track A reuses the integrated suites. The index identifies each originating row and its next evidence. Track B is technical source validation followed by attributable owner acceptance. Track C remains the AI integration teammate's responsibility.

| Track B origin | Source validation and decision needed |
| --- | --- |
| REC-BASE-002 | Taxonomy defines typed category attributes independently of drinkware. Approve the single-category semantic fixture as bounded evidence. A second-category demonstration remains a separate recorded obligation. |
| REC-FIN-001 | Catalog observations are distinct from scenario economics. Current metric reports fractional units at one point and performs no currency conversion. Finance/analytics must accept the synthetic minor-unit assumptions before making any monetary claim. |
| REC-EVT-001 | Kafka delivery coordinates and family sequence are separate from release versions and confer no agent authority. PIM delivery owner confirms visibility of opaque evidence references only. |
| REC-EVT-002 | The outbox event carries observed release/restriction facts. Compliance confirms historical lineage does not stand in for current eligibility. |
| REC-ANL-002 | The demo's cutoff uses dated observations and Bronze receipt history. Analytics must approve the meaning of cutoff and unknown temporal facts. Source v1 does not establish independent effective and recorded dates. |
| REC-ANL-001 | Validate Bronze receipt grain as topic/partition/offset and deduplicated fact identity separately. Approve lineage and completeness disclosures. |
| SEM-001 C6 | Approve the versioned published coordinates and descriptor grants against the actual provider. Gold SQL resolves family/SKU/version; market/channel comes from scope mapping. The point metric disallows cross-version or cross-period aggregation. Catalog, Taxonomy, Compliance and Analytics review their own definitions. |

The native working read now propagates the GraphQL cancellation signal to the loopback request, instead of letting a separately timed provider request linger. Independent proposal timeouts and native authorization remain in place. This is a transport fix, not a change to authoritative business behavior.

### Approved synthetic definitions and closure

The project lead accepted two limits for the selected synthetic lab. Executable publication checks verify both in the current digest. The scenario evaluator already labels evaluated results SYNTHETIC_SCENARIO. Bronze persists source occurrence and ingestion separately. No authoritative service, temporal data or monetary calculation was changed.

| Origin | Disposition and responsible reviewer |
| --- | --- |
| REC-FIN-001 · Agent integration | Closed for the selected boundary. Expected demand is a fractional point in product units. Scenario assumptions and outputs are synthetic projections. Finance/analytics approval is required for any real price, inventory or campaign claims. |
| REC-ANL-002 · Source facts | Closed for the selected boundary. Event v1 does not establish separate effective and recorded time. Keep occurrence and ingestion with their actual meanings. |
| REC-BASE-002 · PIM and agent scope | Project lead and Taxonomy to accept the selected category fixture and disposition of second-category evidence. |
| REC-EVT-001 · Agent | PIM delivery owner to accept the exposed lineage identifiers and reviewed no-authority disclosure. |
| REC-EVT-002 · Projection and agent | Compliance and delivery owner to accept the scope of historical release/restriction evidence and current-authority distinction. |
| REC-ANL-001 · Analytical use | Analytics/Bronze owner to accept receipt grain, fact deduplication, partition coverage and completeness limits. |
| SEM-001 · C6 publication | Catalog, Taxonomy, Compliance and Analytics to sign off on the reviewed descriptor and resolver bindings. |

Track A added an executable GraphQL deadline case. A stalled provider observes cancellation, and only UNAVAILABLE reaches the caller. Fixture regressions cover absence vs denial, expiry projection, and malformed or cross-scope requests. The real connected hold and native idempotency checks are separate. Forced deadline, stale data and disclosure parity through the pinned consumer remain required. The 32 technical rows and 7 AI-review rows are not closed by these narrow checks. See the [existing row dispositions](consequences/index.md#sem-001-acceptance-scope).

### Final source-owner decision docket

These five decisions are for the already selected synthetic slice. [Catalog](../../analytics/semantic-lab/catalog.v1.json) · [Connected evidence](evidence/sem-001-integrated-compensation.txt)

| Origin | Recommended decision and precise closure |
| --- | --- |
| REC-BASE-002 · C6/C8 category scope | Project lead and Taxonomy can approve one scoped category as the SEM-001 contract boundary. Native working/category and typed proposal tests support that category; the existing second-category demonstration obligation stays separate. Record whether Taxonomy attests the projected types/units. |
| REC-EVT-001 · C4 event lineage disclosure | PIM delivery owner can approve exposing opaque evidence references under a separate grant while retaining Kafka coordinates, raw facts and operational details server-side. The event envelope and native evidence paths support this separation. Close after approving the published visibility boundary and checking denial through the selected consumer. |
| REC-EVT-002 · C4 historical/current eligibility | PIM and Compliance should accept that immutable release/forecast lineage answers historical questions while the signed guard controls current recommendations. The actual hold test preserves forecast access and withholds the scenario. Close with Compliance confirmation of safe disclosure and the selected hold interpretation. |
| REC-ANL-001 · C6 Bronze completeness | Bronze/Analytics owner to approve receipt grain as topic/partition/offset, deduplicated source ID separately, and explicit watermark, gap and rejection limitations. Broker replay supports receipt preservation, not completeness beyond observed receipts. Close with source-owner confirmation of those claims. |
| SEM-001 C6 publication | Catalog, Taxonomy, Compliance and Analytics must attest their current descriptors against native operations, Gold scope and GraphQL coordinates. Manifest validation and connected reads support the defined lab subset. Jointly accept the pinned digest and disclosure; no wider catalog certification is implied. |

Project-lead review can record the selected category scope and opaque reference policy together. Compliance, Bronze/Analytics and other affected source-owner attestations remain attributable to those owners. Previously approved fractional-unit, synthetic commercial and limited temporal semantics remain in force.

### Final targeted verification boundary

The forced-expiry profile changes publication age only in the disposable provider. It uses the actual persisted Gold artifact and current signed PIM authority. The expected result is a readable historical version marked stale, denied use of the expired point metric, and STALE from scenario evaluation through the pinned consumer. The current eligibility response can remain ELIGIBLE independently.

Remaining acceptance conditions by existing shared reference: C1 requires injected provider deadline/unavailability through the pinned consumer and trace disclosure review. C2 requires paired scope/identity proof where the row names an untested consumer route. C3 requires the exact unresolved proposal/evidence rejection or review outcomes named in the index. C4 requires the affected row's freshness and lineage scope; wider recovery and replay remain distinct. C6 requires source-owner sign-off. These are grouped by originating row under [Track A verification routing](consequences/index.md#track-a-verification-routing). Model-token metering and durable task-state recovery require the AI integration lead's runtime review and verified synthetic instrumentation before live evaluation. Actual model-token usage, query quality and multi-turn retention are evaluation results, not prerequisites to run the evaluation. Do not expand the pinned runtime on behalf of its permanent owner.
