# Semantic software and data access

**Status:** Architecture proposal for owner and AI integration review. GraphQL is the target for composable reads. The initial slice is synthetic and isolated. Runtime exposure, real data, and live-model evaluation retain their separate approval gates.

## As-is and compatibility

Reviewed the PIM checkout at 932954d and the adjacent Spring AI checkout at ac0894c. The historical master plan remains a record of lifecycle and delivery evidence. The live recovery tracker governs status.

| Boundary | Reusable today | Gap and proposed treatment |
| --- | --- | --- |
| PIM applications | Catalog discovery already returns field-scoped working context, historical release context and proposal progress. Taxonomy owns immutable typed category schemas and validation. Proposal submission binds actor, scope, target versions, typed diff and evidence. Compliance and the availability guard retain current restrictions. | Publish owner-authored concepts, relationships, lifecycle meanings, capability preconditions, approvals and recovery actions. Add a scoped product/context lookup only where the current known-ID discovery cannot answer an approved query. Resolve category attributes using their typed, versioned definitions instead of generating a GraphQL type per category. |
| REST and analytical boundaries | The packaged recovery OpenAPI contract exposes health. Verified scoped application services and analytical loopback fixtures exercise real behavior. Gold supports exact scoped reads. The scenario calculator and PIM eligibility guard are independent of the agent. | Compose reads through resolvers calling these existing application boundaries in process or through the authorized provider. Avoid wrapping legacy HTTP controllers wholesale. Define reviewed service ports for the test-only Gold, metric and PIM bridges before deploying any adapter. |
| Bronze | Receipt grain is a Kafka delivery coordinate. Event identity, family sequence, source schema version, occurred and ingestion timestamps, invalid records, and watermarks already exist. | Catalog the grain and relationships with source ownership and replay/quality definitions. Bronze is lineage input. Agent discovery may see authorized summaries or evidence references. |
| Silver | The connected transform reconstructs release/restriction history and selects commercial observations by effective/recorded time. | Publish typed dataset contracts for SKU, market, channel and period, visibility cutoff, join cardinality, completeness and late-fact handling. Verify each advertised temporal mapping against the actual projection. |
| Gold | Scoped forecast version, model and training versions, cutoff, target period, source receipts and observations already exist. Scenario results preserve policy and evidence. | Define a governed metric catalog with grain, dimensions, aggregation, revenue/contribution, currency, units and time semantics, quality and freshness. The loopback expected-demand metric is a narrow verified read. It is not a catalog of commercial metrics. Expose authorized lineage references without raw receipts. |
| Spring AI | The existing engine has planning, reasoning, thread history, tool allowlists and execution/recovery. The pinned executor has verified six-tool fixtures and a real isolated Gold/PIM loopback. | The Planner hard-codes generic search, repo and SQL examples and concatenates thread history. MCP discovery infers effects from names. Inject the allowed semantic capabilities into planning. Keep bounded versioned references in task state, and register effects and permissions explicitly. Keep the existing engine and independently enforced provider grants. |

The fixed tools couple the agent to particular read shapes if they are its sole discovery interface. Reuse their backend capabilities and keep their fixture and contract baseline. Move composable reads such as metric, forecast, evidence and product context into the GraphQL slice. Keep scenario evaluation, proposal submission, and any comparison that recomputes against a common baseline as explicit business operations. A GraphQL mutation may delegate to the same typed command if later selected. It must preserve idempotency, evidence, optimistic revision and human approval. Neither transport can bypass those rules.

## Target architecture

```mermaid
flowchart LR
  A[Spring AI engine] -->|discover and describe| S[Scoped semantic catalog]
  A -->|bounded query| G[GraphQL read gateway]
  A -->|typed command| O[Governed operations]
  S --> B[Software concepts and capabilities]
  S --> D[Dataset and metric semantics]
  B <-->|stable concept references| D
  G --> P[PIM authorized application services]
  G --> M[Medallion read services]
  O --> P
  O --> M
  P --> K[Kafka facts]
  K --> M
```

PIM owns authoritative operational decisions. Medallion owns analytical results and lineage. The semantic catalog describes meaning and access requirements. Resolver scope, domain checks and database privileges enforce access, including row and field restrictions.

### Metadata model and ownership

| Record | Minimum contract and owner |
| --- | --- |
| Concept | Stable namespaced ID, revision, terms, definition, owning context, typed relationships, identity mapping and lifecycle vocabulary. Domain owners author definitions. Distinguish Family, SKU, Category and Release; connect them using versioned relations with cardinality. |
| Capability | Owner service, inputs/outputs, concept references, resource/field permissions, preconditions, effects, approval, idempotency and version policy, typed outcomes, retry or refresh guidance. Owning application team approves. Preconditions describe the rules tested by the service. Metadata does not execute policy. |
| Dataset / Field / Relationship | Owner, grain and keys, dimensions, types/units, effective/recorded/ingestion semantics, allowed joins with keys, cardinality and time predicate, sensitivity, approved purposes, quality/freshness and lineage. Data owners approve the business mapping and source owners confirm the technical contract. |
| Metric | Definition version, source/grain, allowed dimensions and aggregations, calculation and denominator, financial definition, unit/currency, cutoff, exclusions, quality and evidence references. Analytics and commercial owner approve. |
| Binding | Versioned pointers from a concept/property, capability or metric to GraphQL coordinates, typed operation IDs or dataset fields. Each binding declares visibility and its compatible schema revision. PIM and AI integration jointly verify bindings. |

Example reference chain: `pim:Sku@1` → scoped Gold forecast grain `(family, SKU, market, channel, horizon, cutoff, version)` → `analytics:ExpectedDemand@1` → candidate `Query.forecast`. The SQL implementation can store market/channel in a separately authorized dataset mapping. The catalog must document that mapping explicitly and must never infer authorization from a SKU identifier. A historical release drives point-in-time features. A fresh PIM eligibility check controls any current recommendation.

Start with version-controlled owner-authored manifests validated by JSON Schema. Derive signatures from reviewed SDL, event/DTO contracts and warehouse definitions where practical. Author plain business definitions and role-specific recovery semantics alongside those derived facts. Publish immutable releases with a common catalog/schema manifest revision, digests, an allowed compatibility window and explicit deprecations. CI checks reference integrity, ownership, query coordinates, DTO/error mapping, grain and join cardinality, role visibility and representative resolver behavior. Fail publication on broken references or incompatible changes. Keep business state and authorization rules in their authoritative services.

### Discovery and query contracts

| Contract | Request and result |
| --- | --- |
| discoverSemantics | Search terms, bounded context/kinds, optional pinned catalog revision, cursor and page size. Return authorized ranked descriptors with stable ID, revision, summary, kind, and cursors. Scope derives from authentication. |
| describeSemantics | Bounded set of exact IDs/revisions and sections. Return selectively projected definition, effects, preconditions, joins, temporal semantics, permitted field coordinates, and dependent references. Explicit stale-version and unavailable outcomes expose only authorized safe details. |
| executeQuery | Pinned schema revision, GraphQL document, operation name, typed variables, and request correlation ID. Return data, bounded pagination and structured errors. Validate against the complete server-side schema even when the agent only sees selected fragments. |
| invokeCapability | Approved operation ID, contract revision, typed arguments and idempotency key where applicable. Return evidence and structured outcomes such as stale target, pending review, missing evidence, withheld and unavailable, with safe recovery hints. |

Expose only scoped schema fragments in discovery, with dependency types and allowed relationship paths. Configure field and resource scope independently of discovery. Enforce pagination, depth and complexity budgets including lists, aliases and fragments, a body size and deadline, and auditable cancellation. Scope any batching/caches by effective grant, schema revision and data cutoff. Denied nested fields, counts and errors must not reveal inaccessible resources. Bind resolvers to scoped service results rather than exposing persistence objects, generic table roots, arbitrary joins or unrestricted SQL. Keep authorization at the resolver/service and data boundaries.

In Spring AI, record the user goal, selected concept and schema revisions, selected scope, verified IDs/versions, query or operation receipt and recoverable outcome in task state. Retrieve additional fragments on demand. On a stale or schema mismatch, refresh the affected references and revalidate. Avoid retrying a denied operation or substituting cached availability. Use bounded history and omit secrets and raw tool payloads from traces.

## Proposed sequence and acceptance

1. **Agree the scope and semantic publication contract.** Pin both checkouts, assign PIM, analytics and agent reviewers, and approve initial vocabulary, identities, visibility and resolver/operation boundaries. This is a new architecture workstream under DEC-06 review. Keep it separate from recovery closure evidence.
2. **Publish a minimal catalog and prove scoped discovery.** Model SKU, Family, Category, CategorySchema, release, proposal, forecast, metric and eligibility. Require stable references, reviewed ownership, reproducible catalog build, no orphan bindings, and role-scoped discovery and schema fragments.
3. **Deliver one synthetic vertical slice.** Read category schema and product context, then submit a governed evidence-backed enrichment proposal. Discover an analytical product and metric, retrieve the exact forecast and eligibility, then evaluate a comparable scenario. Reuse the existing application boundaries and Gold/PIM verification. Prove stale target/schema rejection, no unauthorized fields or counts through nested reads, bounded queries and safe errors, correct historical joins, and immediate recommendation withholding after current PIM hold. Confirm unchanged recovery packaging and completed evidence.
4. **Adapt the pinned engine and run the comparison.** Use one orchestration runtime. Replace hard-coded planner context for the semantic profile with explicit bounded capability registration and staged metadata retrieval. First run deterministic engine contracts. Once approved, evaluate fixed tools, schema-only GraphQL, and GraphQL plus software/data semantics using identical backends, grants, model pin, budgets, cases and safety checks. Freeze case set and scoring beforehand. Pair cases covering unfamiliar categories, new read compositions, temporal questions, stale proposals, restricted resources and changing eligibility. Measure goal completion, correctness of joins/metrics and commands, denial and recovery, unsupported claims, metadata/prompt tokens, calls, latency and human clarification/intervention. Record negative findings and paired differences. Require no unauthorized data or action and no recommendation overriding a hold. Judge improved flexibility and context efficiency alongside correctness. Use held-out compositions to test independent task execution.

## Recovery and approval

REC-API-002 provides the scoped discovery base. REC-ANL-003 and REC-ANL-004 remain DONE for their lab scopes. REC-AI-004 remains BLOCKED for live activation. The earlier GraphQL deferral described the verified pilot and activation scope. This proposal makes GraphQL central to the next architecture workstream and requests its isolated implementation scope and acceptance criteria. The pilot transport, fixed-tool baseline and architecture decisions remain traceable. REC-SEC-002, exact consumer contracts, owner-approved scopes, provider pins, credentials, retention and egress still gate activation.

The PIM owner approves the semantic slice, purpose and allowed query/action surface, business definitions, disclosure, and evaluation design. The AI integration lead reviews capability registration, planner/context changes, response and error semantics, and paired consumer evidence. Source owners review grain, join and temporal definitions. No new task status or runtime change is implied by this assessment.

**Repository evidence:** [context map](../context-map.md), [live tracker](remediation-tracker.md), [historical master plan](../designs/master_implementation_plan_tracker.md), [DEC-06](tasks/m0.md#rec-base-008), [recovery HTTP contract](../../contracts/openapi/recovery-api.yaml), [scoped discovery](../../backend-java/pim-bootstrap/src/main/java/com/retail/pim/bootstrap/security/PimCatalogDiscovery.java), [Bronze receipts](../../backend-java/pim-bootstrap/src/test/resources/bronze/receipts.sql), [Gold storage](../../analytics/forecast-lab/gold.sql), [external executor evidence](rec-ai-004-joint-approval.md).

## Approved isolated implementation

The owner approved this direction. See the [SEM-001 workstream](semantic-workstream.md) for ownership, the executable first increment, remaining conformance and the approval boundary.
