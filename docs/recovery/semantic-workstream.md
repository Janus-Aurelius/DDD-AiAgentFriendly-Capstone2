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
