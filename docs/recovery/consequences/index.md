# PIM recovery consequences index

Use the [master tracker](../remediation-tracker.md) for task status, priority, dependencies and approvals. Use this index to track effects of each task on PIM and the agent, carry open issues forward and consolidate them before recovery acceptance.

## Recording and resolving consequences

- Start with the task's proposed solution. Confirm prerequisites and any required approval in the task record before proceeding.
- For each task worked, record expected effects and observed outcomes for each system. At shared boundaries, check reachability, payloads, permissions, visibility, IDs, versions, errors and fallback behavior where applicable. Mark an unaffected side explicitly after review and link the supporting evidence.
- For each open consequence or unexpected error, record the responsible role, follow-up task or decision, and the check required to close it. Record checks that passed, failed or were skipped in the linked implementation record. Keep unresolved items visible across milestones and reconcile them before REC-BASE-011 acceptance.
- **Pending assessment** means this index has no impact review for the task yet. It carries no implication about implementation status or applicability.

The 30 Dec audit column distinguishes original implementation evidence from current integration evidence. “Resolved but verification incomplete” means the producer or decision is in place while the cited paired check is pending. “Superseded” applies only to the scope stated in the row. The C-number maps the item to the shared impact and compensation plan in the [audit report](cross-workstream-audit.md). Original statements and links are retained as historical evidence.

## Recorded consequences

### REC-SEC-001

The [approved decision](../tasks/m0.md#rec-sec-001) selects Option A, with the PIM lead operating the isolated synthetic lab and an empty human business HTTP allowlist. The effects below describe the target boundary.

| Area | Expected effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| PIM access | Business HTTP is unavailable to the agent and to manual smoke clients under the default recovery profiles. Human verification uses isolated fixtures. Any manual business HTTP access requires a separately approved method and path. | PIM lead · [REC-SEC-002](../tasks/m1.md#rec-sec-002) | Packaged fixture checks passed. Business routes, including the SKU route, were absent and the recovery runtime registered no JPA repositories. | **Resolved and verified** · packaged route and JPA isolation; C1 |
| PIM background work and dependencies | Deferred routes and workers, simulated dispatch and unnecessary dependency listeners remain off in the recovery profile. Unknown storefront state cannot produce an available result. | PIM lead · [REC-SEC-002](../tasks/m1.md#rec-sec-002) | The recovery worker checks and failed database startup check passed. Compose configuration validation passed. Isolated Compose reachability passed. | **Resolved and verified** · worker and Compose evidence; C1 |
| AI integration | Use a pinned synthetic client fixture. Live SKU lookups, Taxonomy reads and mutation tools are outside the approved boundary. Access changes affect reachability. The decision adds no API or tool payload, ID, version or error-code changes. | AI integration lead · joint review with PIM in [REC-SEC-002](../tasks/m1.md#rec-sec-002) | Open. Pin the fixture or consumer and verify published, withheld, unknown and unavailable outcomes. For disabled or unreachable PIM, report unavailable, suppress cached product details and avoid fallback to another PIM route. A live demo requires a separate owner decision and joint review. | **Cross-workstream incompatibility** · legacy 404 differs from unavailable; C1 |

### REC-SEC-002

| Area | Expected effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| PIM runtime | Recovery startup exposes limited local health metadata, with business HTTP and background integrations gated. Existing persistence tests need isolated full-context assembly. | PIM lead · [REC-SEC-002 evidence](../tasks/m1.md#rec-sec-002) | Passed packaged profiles, direct Catalog rejection, dependency failure, restart and seven PostgreSQL 16 cases. Isolated Compose reachability passed. | **Resolved and verified** · health-only packaged profiles; C1 |
| AI integration | Live PIM access stays disabled in recovery. Agent work uses a pinned synthetic fixture and treats the live backend as unavailable. | AI integration lead · joint review with PIM | Provider route absence verified. At agent revision ac0894c, a fixture probe found route-absent HTTP 404 reported as NOT_FOUND. Connection failure reported UNAVAILABLE. The probe found no stale product details or route fallback. Owner deferred the REST repair. Preserve this evidence for the later semantic layer and transport review. A future live interface must demonstrate transport-specific unavailable, withheld and stale outcomes before exposure. [Fixture cases](../tasks/m1.md#rec-sec-002) | **Cross-workstream incompatibility** · pinned client still maps absent route to NOT_FOUND; C1 |

### REC-BASE-003

| Area | Expected effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| PIM compatibility and rollback | Versioned additive upgrades preserve legacy identities and pending records. Keep a pre-change backup and restore to an isolated copy on failure. Missing retained-data and consumer manifests limit the decision to synthetic fixtures. | PIM lead · [REC-DATA-003](../tasks/m1.md#rec-data-003) | Open. Compare fresh and upgraded PostgreSQL 16 schemas, rerun the upgrade, inject an interruption and reconcile restored IDs, holds, checksums and pending outbox records. | **Superseded** · fresh boot supersedes retained-data rehearsal for disposable lab; C7 |
| AI integration | Consumers use pinned synthetic expectations for IDs, versions, visibility, error behavior and unavailable PIM. Live PIM access remains disabled. | AI integration lead · joint review with PIM | Open. Verify affected fixture expectations during downstream contract work and document consumers before any proposed live compatibility window. | **Resolved but verification incomplete** · synthetic baseline pinned; actual semantic compatibility window unverified; C1 |

[DEC-07 decision](../tasks/m0.md#rec-base-003)

### REC-DATA-003

The owner replaced the upgrade and restore prerequisite with fresh PostgreSQL 16 boot verification for the disposable lab. The fresh-boot gate passed.

| Area | Expected effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| PIM | Keep existing SQL initialization for the empty PostgreSQL lab. Retained-data adoption would require a separate decision. | PIM lead · [Migration plan](../tasks/m1.md#rec-data-003) | Passed fresh SQL install, mapped schema validation, seeded rule read and packaged PostgreSQL readiness. Live Compose startup remains unverified. | **Resolved and verified** · fresh PostgreSQL boot passed; retained data is separate; C7 |
| AI integration | Preserve IDs, versions, visibility and errors for legacy reads in synthetic fixtures. Live agent access stays disabled. | AI integration lead · joint review | Open. Check pinned consumer fixture expectations for affected reads. | **Resolved but verification incomplete** · legacy identity preservation requires consumer mapping; C2 |

### REC-BASE-012

| Area | Effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| PIM and AI scope | The supplied English v0.2 proposal anchors the course scope review. Exact obligations from the missing charter source remain unverified. The AI runtime and live access require their own decisions. | PIM owner and supervisor · [REC-BASE-002](../tasks/m0.md#rec-base-002). AI integration lead reviews shared scope. | Owner source choice recorded and file fingerprint matched. Open for explicit disposition of historical obligations and approval of demonstration and evaluation scope. | **Resolved but verification incomplete** · source verified and delegation recorded; residual historical obligation inventory belongs to BASE-011; C8 |

### REC-BASE-002

The revised owner direction adds complete governed lifecycle coverage, one minimal second-category end-to-end path, happy and adverse historical cases, a gated live-agent experiment and a synthetic forecasting experiment. The PIM owner approved these additions, including a required forecasting demonstration with a separate acceptance gate. DEC-01 is final under the supervisor’s delegation as reported by the PIM owner. Core recovery and forecast grading have separate gates.

| Area | Expected effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| PIM and agent scope | Drinkware is a demonstration fixture. Category schemas define typed attributes and applicable units, while shared PIM models and contracts remain category-independent. Agent integration stays fixture-only pending its separate gate. | PIM owner and supervisor with AI integration review · [DEC-01 scope selection](../tasks/m0.md#rec-base-002) | Owner selected one synthetic Vietnam online channel and one durable projection. Open for supervisor concurrence on historical deferrals and AI review. Use the [two-category fixture](../fixtures/rec-base-002.json) to verify reuse across discovery, validation and storage. Static fixture checks passed; runtime verification is open. The revised scope adds a minimal second-category end-to-end journey. Approve the live-agent and forecast evaluation scope before enabling those paths. | **Resolved but verification incomplete** · owner accepted scope under delegated authority; full semantic second-category parity still needs evidence; C6/C8 |

### REC-BASE-004

| Area | Expected effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| PIM and agent authority | Proposed local staging preserves source evidence. Versioned Taxonomy schemas drive validation. Catalog remains the canonical writer after authorized review. Agent confidence and supplier assertions confer no approval authority. | PIM owner and data steward with AI integration review · [DEC-02 preparation](../tasks/m0.md#rec-base-004) | PIM direction approved. REC-BASE-002 is complete. The data steward confirms protected-field precedence, human review and traceable corrections. The AI lead pins a fixture revision and reviews version, typed unit, evidence, visibility and denial expectations with PIM. Keep live access disabled. See [AI integration actions](../tasks/m0.md#rec-base-004). | **Resolved but verification incomplete** · staging and precedence implemented; semantic evidence and field mapping pending; C3 |

### REC-BASE-005

| Area | Expected effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| PIM writes and releases | Proposed family-level conflict boundary prevents silent child overwrites and can reject disjoint concurrent edits. Immutable releases keep exact membership; effective visibility remains subject to current restrictions. | PIM owner and architecture review · [DEC-03](../tasks/m0.md#rec-base-005) | Open. Owner approved the version semantics. See [REC-DATA-005](#rec-data-005) for PostgreSQL evidence. | **Accepted trade-off** · approved family version boundary and contention trade-off, REC-DATA-005 proved races; C3 |
| Agent | Stale proposals require refreshed context and review. Working revisions and released content carry separate identity and visibility expectations. | AI integration lead · pinned fixture review | Open. Verify revision/schema tokens and stale conflict behavior without automatic retry. | **Resolved but verification incomplete** · agent refresh needs structured target and paired consumer proof; C3 |

### REC-DATA-005

| Area | Effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| PIM write conflicts | Every save through the Catalog aggregate repository advances the checked root write token. Stale same-family edits can conflict, including edits on disjoint SKUs. A conflict rolls back the transaction and the caller can reload before retrying. | PIM lead · [REC-DATA-005 evidence](../tasks/m2.md#rec-data-005) | Passed independent PostgreSQL sessions, hold preservation, last-SKU retirement, fresh retry and the Catalog HTTP 409 response. The deferred bundle SQL path remains gated. | **Resolved and verified** · PostgreSQL stale-conflict rollback and retry; C3 |
| AI consumer | Future write-capable consumers must handle HTTP 409 by refreshing context and requesting review where needed. The current fixture-only agent and its published SKU read contract retain their existing behavior. No new permission is granted. | AI integration lead · REC-AI-003 and REC-API-001 review | Verify conflict handling against a pinned consumer fixture before enabling write tools. | **Resolved but verification incomplete** · semantic consumer needs exact refresh/conflict mapping; C3 |

### REC-DOM-001

| Area | Expected effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| PIM authoring and release | New SKUs start in draft, gain eligibility through governed review, and remain outside publication until the relevant checks pass. Historical data continues through the restore path. | PIM lead · [Lifecycle plan](../tasks/m2.md#rec-dom-001) | Draft, review and activation passed on PostgreSQL 16. Only the test fixture supplies trusted activation evidence. Deployed Compliance and media integrations remain gated. | **Resolved and verified** · governed draft and activation fixture; C3 |
| AI integration | Draft and ineligible SKUs can be withheld by the published lookup. The existing tool payload is retained and live recovery access remains gated. | AI integration lead · provider/consumer review | Open. Confirm pinned published, withheld, and prior-release outcomes. | **Resolved but verification incomplete** · semantic published and withheld consumer behavior pending; C1/C4 |

### REC-BASE-006

| Area | Expected effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| Holds, publication and recall | Exact hold clearance preserves independent restrictions. Release requires current scoped evidence. The lab emits committed restriction facts; external urgent alerts and PONR are fixture-only. | Compliance/product owner and PIM lead · [DEC-04 approval](../tasks/m0.md#rec-base-006) | Decision complete. Verify two-hold clearance, policy-only invalidation, real transaction races and replay when the assigned tasks are eligible. | **Resolved and verified** · guarded hold, clearance and replay covered downstream; urgent alert remains separate; C4 |
| AI and consumer visibility | Withhold details when current scope or eligibility is unknown. Agent fixture has no authority to publish or clear holds. | AI integration lead with PIM review | Open. Pin withheld, unavailable and stale result cases and verify no cached details, stale resurrection or route fallback. | **Resolved but verification incomplete** · scope and stale-state disclosure in semantic consumer remains open; C1/C4 |

### REC-FIN-001

| Area | Effect | Owner and follow-up | Evidence or closure criteria | 30 Dec audit disposition |
| --- | --- | --- | --- | --- |
| Catalog authoring | Missing ERP price/currency does not block authoring or activation. Stored observations stay readable. Submission requires an effective EACH record and positive dimensions. | PIM lead · [REC-FIN-001](../tasks/m2.md#rec-fin-001) | Verified nullable observations, preservation of stored values and currently effective logistics on PostgreSQL 16. Clients supplying an observation must supply both value and currency. | **Resolved and verified** · nullable observations and effective logistics persisted; C4 |
| Agent integration | Current read-only tool still exposes no selling price. Future proposed fields must distinguish typed product facts from external price or stock observations. | AI integration lead with PIM | Keep live access gated. Review future field proposals and client null handling with the relevant API work. | **Resolved but verification incomplete** · currency/price ownership and null semantics need metric review; C4 |

### REC-BASE-007

| Area | Proposed consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM delivery | One acknowledged poller and one durable relational channel projection. Preserve per-context outboxes and reconcile via the same sender. Verify broker outage, duplicates, ordering and rebuild with PostgreSQL and Kafka after approval. | **Resolved and verified** · relay, durable projection and recovery verified by REC-TEST-003; C4 |
| Agent and analytics | Channel state is derived and can lag. Agent fixtures must surface stale or unavailable results. Forecasting retains a separate analytics gate. [DEC-05 brief](../tasks/m0.md#rec-base-007) | **Resolved but verification incomplete** · consumer must distinguish historical lag and authority; C4 |

### REC-BASE-008

| Area | Proposed consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Agent runtime | The separate Spring AI service becomes the gated live lab runtime. Pin consumer, provider and model revisions, and verify unavailable behavior using the selected future interface before the live run. | **Resolved but verification incomplete** · pinned engine and analytical loopback passed; provider and semantic profile approvals pending; C5 |
| PIM and steward authority | Thin HTTP tools operate within approved permissions. Canonical approval and release stay in PIM; live asset and locale extensions stay gated. [DEC-06 brief](../tasks/m0.md#rec-base-008) | **Superseded** · GraphQL is the approved target for composable reads; typed commands and REST baseline retained; C1/C3 |

### REC-EVT-001

| Area | Effect and next check | 30 Dec audit disposition |
| --- | --- | --- |
| PIM and channel projection | Approved v1 facts preserve family ordering, exact release membership and independent restriction identity. Unknown versions, conflicts and gaps need replay or a trusted checkpoint before availability. Candidate schema fixtures passed. Runtime compatibility, ordering and delivery remain open. [Event task](../tasks/m3.md#rec-evt-001) | **Resolved and verified** · REC-TEST-003 and Bronze reconciliation cover isolated v1; C4 |
| Agent | The event stream carries no supplier evidence or additional agent authority. Derived state remains subject to freshness and PIM visibility rules. Review the candidate with the downstream consumer before adoption. | **Resolved but verification incomplete** · approved events grant no visibility; verify resolver and consumer DTO isolation; C4 |

The owner approved v1 for the isolated Vietnam online projection. Applying the gap policy can temporarily withhold a whole family in the channel. Replay or a trusted checkpoint must include restrictions and retirements before visibility resumes. Existing legacy consumers remain on their configured topic. Producer and projection validation must enforce SKU membership and event identity beyond JSON Schema.

### REC-ARCH-001

| Area | Effect and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM module ownership | Compliance reads working Catalog facts and scoped Taxonomy rule facts through owner ports. PostgreSQL verified matching and persisted report parity. The deferred Redis startup query was removed. A future cache activation needs a rebuild from an approved owner feed. [Implementation record](../tasks/m2.md#rec-arch-001) | **Resolved and verified** · owner ports and parity verified; deferred Redis is separate; C6 |
| Agent interaction | No public HTTP or tool contract, permission or visibility changes. The internal read boundary stays independent of the later semantic layer and transport decision. | **Resolved and verified** · internal change introduced no agent payload or permission; C6 |

### REC-SEC-003

| Area | Proposed consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM | Added a disposable signing-key fixture and Spring JWT boundary for human and machine access tokens. Disposable Keycloak verified human and service issuance, rotation and issuer outage handling. Provisioning must include the `basic` scope or equivalent subject mapper, the explicit PIM audience and separate mapped clients. Use trusted principal identity for attribution. Keep packaged readiness and business route isolation. Loopback fixture passed expiry, spoofed body actor, cross-role access, signing-key rotation and rejection of an unknown key during outage. [Identity decision](../tasks/m2.md#rec-sec-003) | **Resolved and verified** · synthetic/Keycloak identity boundary verified; C1 |
| AI and future transports | No agent credentials or live routes are introduced. A future semantic/GraphQL implementation can reuse the authenticated actor model after separate review. Command authorization remains with REC-SEC-004. | **Resolved but verification incomplete** · distinct scoped provider and agent deployment audiences remain unverified; C1/C2 |

### REC-EVT-004

| Area | Effect and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM and operations | The isolated broker uses explicit v1 routing, separate relay and projection ACLs, and one group per effect. The former global override no longer changes legacy listener group IDs. If a retained environment used that override, reconcile each effect before any offset transfer. Replicas share the same group and should use committed checkpoints. [Implementation record](../tasks/m4.md#rec-evt-004) | **Resolved and verified** · isolated ACL, group and routing evidence; C4 |
| AI and projection | The verification group is a disposable fixture. Agent access stays gated and carries no broker credentials or new permissions. REC-EVT-005 owns transactional receipt and effect. REC-OPS-002 owns operational listener readiness and lag. | **Resolved and verified** · no broker grant to AI in isolated profile; C1 |

### REC-BASE-009

| Area | Consequence and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM and grading | Core safety outcomes remain hard gates. Latency is a lab target, with misses reported against the recorded environment. Forecast grading requires a reproducible comparison, even if synthetic lift is absent. | **Resolved and verified** · approved lab protocol and separate forecasting evidence; C8 |
| AI and research | Match authority and inputs across adapters. Keep live execution gated and distinguish fixture results and single-participant feasibility from broader claims. Retain synthetic traces and pin model and fixture revisions. [Approved DEC-08 protocol](../tasks/m0.md#rec-base-009) | **Resolved but verification incomplete** · matched three-arm semantic evaluation has not run; C8 |

### REC-SEC-004

| Area | Consequence and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM authority | Approved per-command grants bind actors to the actual resource, fields and scope. Distinct submitter and reviewer identities require separate synthetic fixture accounts. Paths lacking exact hold, reviewed revision or policy bindings stay gated. [Decision brief](../tasks/m2.md#rec-sec-004) | **Resolved and verified** · scoped lab grants enforce exact command authority; C3 |
| Audit and operations | The manual draft journal shares the write transaction. PostgreSQL verified stored attribution and rollback when the audit insert fails. This first slice logs denials with a sanitized reason. Draft edits also require an exact working version and roll back with their audit. Publisher grants bind family, market and channel. Isolated review decisions now retain the reviewer and grant policy version alongside the original evidence-bound proposal. Duplicate decisions conflict. Evidence reads filter protected fields and separately journal denied or unavailable attempts. Schema publication requires a versioned category grant and atomic Taxonomy audit. All supported lab commands durably record bounded failures. Legacy policy mutation and recall remain isolated. New adapters require their own endpoint coverage before exposure. | **Resolved but verification incomplete** · lab audits verified; additional adapter endpoint and receipt audit pending; C1/C3 |
| AI and consumer | Proposal submission conveys no review, publish or clearance power. Existing fixture-only access stays gated. Shared error and evidence visibility contracts require AI integration review before adoption. | **Resolved but verification incomplete** · agent evidence and safe error mapping pending; C1/C3 |

### REC-ARCH-002

| Area | Consequence and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM and CI | Cross-context private Java references, new domain framework dependencies, qualified foreign SQL and cross-schema foreign keys fail the CI verification lane. Existing named exceptions preserve compatibility and carry review points. [Implementation record](../tasks/m2.md#rec-arch-002) | **Resolved and verified** · CI boundary and named exception evidence; C6 |
| Agent integration | Published ports and event types remain available under their existing gates. The architecture checks add no permissions or payload changes. | **Resolved and verified** · module guardrails add no permissions or payload changes; C6 |

### REC-HOLD-001

| Area | Consequence and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM | One family transaction persists the SKU state and hold reasons. Unmatched legacy clearance is a no-op. Unknown historical holds require reconciliation, and the derived no-active-SKU marker follows the aggregate. [Implementation record](../tasks/m2.md#rec-hold-001) | **Resolved and verified** · transactional scoped fixture evidence and conservative uncertainty; C4 |
| AI and channel | Existing exposure stays gated. Exact scoped hold IDs, versions, clearance evidence and the associated visibility or event behavior remain downstream. | **Resolved but verification incomplete** · consumer hold/version visibility still needs paired transport proof; C4 |

### REC-HOLD-002

| Area | Consequence and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM | Independent IDs and exact-version clearance preserve overlapping holds. Unknown legacy strings retain their withholding effect and original provenance limits. Hold mutations and the opt-in release veto serialize on the family row. REC-POL-002 owns fresh eligibility following clearance. [Implementation record](../tasks/m2.md#rec-hold-002) | **Resolved and verified** · exact independent holds and race checks; C4 |
| Agent and channel | No command or evidence visibility changes are exposed. Lot ambiguity withholds the SKU within the applicable channel scope. REC-EVT-002 owns committed facts, and future consumer review needs to preserve withholding across stale or reordered inputs. | **Resolved but verification incomplete** · committed lot withholding checked; agent stale/reordered contract pending; C4 |

### REC-POL-001

| Area | Consequence and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM and policy | The proposed shared assessment requires explicit scope and exact subject. Preserve the verified capabilities of the existing engine with a guarded compatibility profile. Scope-less revisions and unsupported mandatory rules may withhold eligibility until reviewed. Assessment and human approval remain separately attributable. [Decision brief](../tasks/m2.md#rec-pol-001) | **Resolved and verified** · guarded assessment verified in approved scope; C4 |
| Agent and downstream | No live permission, transport or payload change. Future consumers need to preserve unavailable, blocked and stale outcomes. REC-POL-002 retains policy freshness and release recheck. | **Resolved but verification incomplete** · consumer unavailable vocabulary requires review; C1/C4 |

### REC-POL-002

| Area | Consequence and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM | Guarded release holds shared Taxonomy locks through commit. Policy writes can wait for an in-flight release. Historical reports require exact subject, version and scope. Previously cleared targets require fresh schema, policy and hold checks before release. [Implementation record](../tasks/m2.md#rec-pol-002) | **Resolved and verified** · fresh schema, policy and hold gate verified on release; C4 |
| Agent and downstream | No payload or permission change. Consumers must continue to treat absent or stale eligibility as unavailable. | **Resolved but verification incomplete** · semantic read must preserve stale-withholding behavior; C4 |

### REC-TAX-002

| Area | Consequence and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM and Taxonomy | Subtree moves update all paths and levels atomically. Concurrent writers serialize on existing category rows. Physical deletion stays disabled to protect category references. [Implementation record](../tasks/m2.md#rec-tax-002) | **Resolved and verified** · atomic subtree and stable identities verified; C6 |
| Compliance and agent | Existing category IDs and ancestry readers are preserved. Versioned category schemas belong to REC-TAX-001, and no new route or agent permission is exposed. | **Resolved and verified** · existing ancestry and permission boundaries preserved in scope; C6 |

### REC-TAX-001

| Area | Consequence and next action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM | New schema publications append one version and retain older definitions. Revalidate against the new exact schema before using stored values in a current decision. REC-POL-002 and REC-DOM-002 can use the versioned owner port. [Implementation record](../tasks/m3.md#rec-tax-001) | **Resolved and verified** · immutable schema versions and historical/current validation; C3 |
| AI integration | Future proposals must identify category and schema version, and preserve typed values, units and stable validation outcomes. No transport, live data visibility or write permission was added. Review the external mapping during the applicable integration task. | **Resolved but verification incomplete** · agent must bind exact schema and typed units to proposal; C3 |

## REC-DOM-002

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM | Release versions are family-wide. Scoped histories can skip version numbers as releases are recorded in other scopes. Keep current eligibility independent of history. Release manifests bind exact SKU versions to persisted policy decisions and the validated category schema. Use those recorded references in downstream delivery and discovery. | **Resolved and verified** · scoped immutable release lineage PostgreSQL verification; C4 |
| Legacy | Retain old snapshots. Treat missing release history as unknown until provenance is established. | **Accepted trade-off** · preserve unknown provenance within approved historical scope; retained migration separate; C7 |
| AI integration | Review identity, version addressing, scope visibility and missing-release errors when agent contracts are defined. Internal history conveys no permission or availability. Keep live agent access gated. [Implementation record](../tasks/m3.md#rec-dom-002) | **Resolved but verification incomplete** · semantic history IDs, visibility and availability distinction need paired check; C2/C4 |

## REC-AI-001

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM | Submissions are pending proposals bound to actor, evidence, exact target and versions. A successful receipt acknowledges storage. Confidence is optional provenance and cannot approve a proposal. An authorized evidence read shows the recorded human decision status. Review must resolve the stored submitter and recheck target versions before any decision or promotion. | **Resolved and verified** · isolated typed submission and evidence authority verified; C3 |
| Replay | Exact replay returns the original receipt, including after a schema update. Changed content or provenance under an existing actor/key conflicts. Use a new key for a revised submission. | **Resolved and verified** · actor/key exact replay and changed-content conflict verified; C3 |
| AI integration | Packaged business routes remain gated. The accepted loopback fixture covers proposal and evidence behavior. The semantic adapter must verify evidence visibility, version fields, pending receipts and conflicts again through its actual provider and consumer interfaces. [Implementation record](../tasks/m3.md#rec-ai-001) | **Resolved but verification incomplete** · existing loopback passed; semantic DTO and sanitized evidence need paired verification; C3 |

## REC-AI-002

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM review | The exact proposal is decided as a unit. A partial reviewer grant denies the full decision. Category protection overrides direct draft grants. Supplier and machine assertions remain staged or pending. The verified review decision carries attribution and prior values. The downstream promotion commands must recheck the exact decision and versions before writing canonical facts. Preserve the original evidence and prior-value snapshot. Treat prior values missing on older decisions as unknown. | **Resolved and verified** · guarded review and downstream exact promotion evidence; C3 |
| Semantic layer and agent | Resolve object, field and evidence visibility in PIM. Map typed schema discovery, exact versioned proposal operations and sanitized conflict/denial outcomes before activation. Pair provider and consumer checks. [Integration follow-up](../tasks/m3.md#rec-ai-002) | **Cross-workstream incompatibility** · semantic proposal fixture lacks native target/evidence/idempotency shape; C3 |

## REC-INT-001

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Supplier staging | Keys are supplier-scoped. Exact raw-text retries preserve the receipt. Changed payloads require a new key. A correction links to the quarantined original and preserves both records. | **Resolved and verified** · supplier-scoped replay and correction provenance verified; C3 |
| Catalog and Taxonomy | Staged values are candidates validated against a recorded schema version. REC-INT-002 must recheck current validity and authority before promotion. | **Resolved and verified** · REC-INT-002 checks stored schema and candidate authority; C3 |
| Exposure and retention | Keep real supplier evidence and agent access gated. Review data rights, retention, visibility, idempotency and quarantine outcomes before enabling an external adapter. [Implementation record](../tasks/m3.md#rec-int-001) | **Deferred extension** · real evidence rights and retention require separate scope; C7 |

## REC-API-001

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM HTTP | Point operators at the recovery readiness specification. The context OpenAPI URLs and DTOs describe gated design surfaces. | **Resolved and verified** · packaged readiness contract accepted; C1 |
| Provider acceptance | The owner accepted packaged closure. The future business adapter must verify denied, missing, stale, invalid and replay outcomes with server-derived scope and typed facts before route activation. | **Resolved but verification incomplete** · actual analytical loopback passed; native operational semantic provider unverified; C1/C3 |
| Semantic layer and agent | Reuse the approved internal PIM authority. Review concrete identifiers, version tokens, field and evidence visibility and safe errors with the AI integration lead before running consumer acceptance. [Implementation record](../tasks/m3.md#rec-api-001) | **Resolved but verification incomplete** · joint identifiers and error contract still pending; C2/C3 |

## REC-AI-003

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Catalog | Promotion writes working draft SKU facts once. The family write token advances. Release and hold state stay governed by their own commands. Include the recorded proposal, review and policy identities in the provenance chain. | **Resolved and verified** · one working revision effect and independent release/hold; C3 |
| Caller and semantic layer | Exact authorized replay returns the original receipt. Stale or changed operations conflict and require refresh and, where applicable, a new review. Preserve error and visibility semantics in the provider/consumer contract. [Implementation record](../tasks/m3.md#rec-ai-003) | **Resolved but verification incomplete** · real PIM retries pass; external semantic recovery not proven; C3 |

## REC-EVT-002

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| PIM | The opt-in recovery outbox records only committed release, restriction and retirement facts. The shared per-family sequence is separate from content and release versions. Preserve stored identity and ordering through delivery. | **Resolved and verified** · committed ordered facts and durable identity; C4 |
| Projection and agent | Lot ambiguity projects a scoped withholding fact without exposing lot details. Clearance requires recheck. A projection starting from legacy state needs a verified authoritative checkpoint. Kafka acknowledgement, replay and consumer visibility remain downstream. [Implementation record](../tasks/m3.md#rec-evt-002) | **Resolved but verification incomplete** · selected ledger and withholding pass; legacy checkpoint and consumer exposure separate; C4 |

## REC-EVT-003

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Delivery | Acknowledgement and database completion can separate during failure. The relay resends the original event identity and family key. REC-EVT-005 must deduplicate consumer effects transactionally. | **Resolved and verified** · durable deduplication demonstrated in REC-EVT-005/TEST-003; C4 |
| Operations | An exhausted head blocks its family. Correct the failure and redrive the same event once with a recorded reason. Keep the family withheld if redrive fails. Disabling the new sender preserves row state. | **Resolved and verified** · bounded redrive and failure behavior proved by REC-OPS-002; C4 |
| Agent and projection | The sender grants no access and supplies no availability guarantee. Preserve gap, withholding and recovery behavior in the consumer and any later semantic interface. [Implementation record](../tasks/m4.md#rec-evt-003) | **Resolved but verification incomplete** · agent mapping of provider recovery and stale signals pending; C1/C4 |

## REC-EVT-005

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Delivery | Exact replays do not repeat effects. Unknown database failure retries at the same broker position. Validated poison and gaps advance only after durable quarantine. | **Resolved and verified** · durable receipt, replay and quarantine fault evidence; C4 |
| Projection | Unresolved quarantine withholds the affected family or stream. Rewind the same group for exact gap replay after its predecessor is applied. A full visibility projection must preserve this gate. [Implementation record](../tasks/m4.md#rec-evt-005) | **Resolved and verified** · approved projection withholds on unresolved gaps and replay passed; C4 |

## REC-READ-001

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Channel projection | The durable view exposes exact released SKU evidence only when local restrictions and gaps permit it. Retain independent hold and tombstone identities through rebuild. | **Resolved and verified** · scoped durable projection and restriction-aware rebuild; C4 |
| Availability and agent | A released member supplies historical stream evidence. Verify current authority, freshness and safe unavailable behavior before any storefront or semantic exposure. [Implementation record](../tasks/m4.md#rec-read-001) | **Resolved but verification incomplete** · authoritative guard verified, semantic freshness still needs paired coverage; C4 |

## REC-READ-002

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Recovery | Rebuild requires a complete retained authoritative v1 stream. Reconcile at the chosen watermark and preserve Kafka offsets and unresolved poison or conflicts. | **Resolved and verified** · complete-stream rebuild and watermarks verified; C4 |
| Cutover | A failed rebuild retains the earlier committed view. Exact Kafka replay after cutover has one effect. Keep current authority and freshness checks in the exposure path. [Implementation record](../tasks/m4.md#rec-read-002) | **Resolved and verified** · failed rebuild and one-effect replay evidence; future provider scope remains separate; C4 |

## REC-SAFE-001

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Eligibility | A projection match is checked against the current Catalog release and authority evidence. Unknown, stale or unavailable evidence withholds the result. Explicit simple SKU scope applies. | **Resolved and verified** · authoritative fail-closed simple SKU guard including actual hold; C4 |
| Exposure | PIM eligibility carries no commercial availability promise. Any storefront or semantic adapter must preserve bounded checks and safe error visibility. [Implementation record](../tasks/m4.md#rec-safe-001) | **Resolved but verification incomplete** · semantic/external deployment transport disclosure still pending; C1/C4 |

## REC-OPS-002

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Delivery | Internal metrics report durable backlog and unresolved quarantine. Sequence lag measures committed Catalog facts versus applied projection facts. It includes unsent facts and is distinct from Kafka consumer offset lag. | **Resolved and verified** · internal backlog and separate lag verified; C4 |
| Operator access | The isolated lab uses individual database logins and a restricted group role. Inspection reveals event UUIDs and queue positions only to operators. Redrive preserves event identity and is capped once. Durable acceptance or denial is audited; delivery still depends on the broker and consumer. Use the admin connection for provisioning and keep operator membership out of app and agent deployments. [Implementation record](../tasks/m4.md#rec-ops-002) | **Resolved and verified** · isolated audited redrive and one effect verified; C4 |
| Readiness | Packaged HTTP health is database-only. The opt-in relay reports coarse database and Kafka topic readiness transitions in logs. Topic leadership and database access are separate signals from broker acknowledgement, data freshness and consumer progress. Observe readiness alongside backlog in REC-OPS-003. | **Resolved and verified** · bounded reconnection and full reactor passed; C4 |
| Agent behavior | The agent requires zero operator integration for normal PIM business reads or refinement. When the semantic/GraphQL contract lands, map stale or unavailable PIM evidence to an explicit unavailable result the agent can recognize. Verify the service identity, field visibility, version tokens, and timeout behavior on both sides. Keep event UUIDs, queue positions, audit notes, credentials, and redrive outside agent schemas, tool arguments, and prompts. | **Resolved but verification incomplete** · keep operator surface out of agent; verify semantic error recovery; C1 |
| Estimated work when the agent arrives | Plan about 1–2 engineering days jointly across PIM and AI for one agreed read flow after the semantic contract and fixture are available: agree the status/error mapping, wire it, then run healthy, stale, unauthorized, timeout, and recovery checks. GraphQL implementation and the readiness rehearsal are separate. Operator assistance through AI would need a separate decision, human authorization, and its own estimate. | **Resolved but verification incomplete** · historical estimate covers one read only; dependent on reviewed shared contract; C1 |

## REC-OPS-003

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Restore and upgrades | The pinned manual path preserved synthetic release, hold, delivery and quarantine evidence. Operators should compare the restored database watermark with broker offsets before restarting delivery. Database archives carry no Kafka offset state. | **Resolved and verified** · synthetic archive/restore evidence, checkpoint responsibility stays explicit; C7 |
| Agent integration | Keep guarded reads unavailable when evidence freshness is unknown during restore. When a semantic adapter exists, verify it handles unavailable and withheld responses during a synthetic interruption and recovers after authority catches up. The agent needs no backup or operator permissions. [Lab runbook](../lab-restore-runbook.md) | **Resolved but verification incomplete** · semantic unavailable and recovery evidence still needed; C1/C4 |

## REC-INT-002

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Supplier mapping | Product codes are scoped to a trusted supplier/category mapping. Unmapped sources are denied. Onboarding a real source needs approved canonical IDs, a named submitter, a durable mapping lifecycle, and exact receipt lineage. | **Deferred extension** · real supplier onboarding and mapping lifecycle outside current activation; C7 |
| AI handoff | Supplier receipt ID stabilizes retries. Re-import needs fresh review. Preserve receipt, proposal, review and version relationships in the semantic adapter without exposing raw supplier evidence to the agent. | **Resolved but verification incomplete** · semantic handoff must preserve receipt lineage and filter sensitive evidence; C3 |

## REC-API-002

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Scope and versions | Working and historical reads use different version tokens. Field grants and historical market/channel grants must be carried into the future resolver. History makes no promise of current availability. | **Cross-workstream incompatibility** · known-ID scoped producer differs from prior analytical fixture working-root assumption; C2 |
| AI handoff | Map scoped discovery and proposal status into the approved semantic contract. Keep evidence on its separate human audit path. Verify denied, stale, unavailable and successful flows with the AI teammate before exposure. | **Resolved but verification incomplete** · actual working-context consumer and native status mapping pending; C2/C3 |

## REC-TEST-002

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Verification boundary | The isolated journey proves committed releases, restrictions and outbox facts with signed synthetic identities. Kafka delivery, replay and projection recovery extend this path in REC-TEST-003. | **Resolved and verified** · isolated signed journey and downstream delivery verification; C4 |
| Agent and steward handoff | The future adapter must retain actor-specific visibility, exact target/version checks, and hold denial. Reuse the test cases and synthetic data while adding the approved provider/consumer and steward interaction checks. | **Resolved but verification incomplete** · reuse fixtures for actual semantic operational provider/consumer; C3 |

## REC-TEST-003

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Delivery and recovery | The selected channel preserves event identities and scoped holds through replay and rebuild. Compare authority, inbox and broker watermarks separately before resuming any retained environment. | **Resolved and verified** · replay preserves scope, identity and held state; C4 |
| AI integration | A future semantic provider must preserve unavailable and withheld outcomes across outage and recovery. The agent needs no broker credentials, offsets or redrive permissions. The isolated audit group verifies separate consumption without activating an analytics capability. | **Resolved but verification incomplete** · verified analytical loopback complements, does not cover semantic recovery faults; C1/C4 |

## REC-TEST-004

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Lab scope | The timed run measures internal PIM authority with one SKU per family, PostgreSQL, and one Kafka partition. Record scheduler delay and relay cadence alongside response p95 and inbox lag. Larger families and higher sustained rates need separately approved measurements. | **Accepted trade-off** · owner-approved lab workload and recorded latency envelope; expansion measured separately; C7 |
| Agent integration | Keep future GraphQL, network and model latency separate from the PIM authority baseline. Reuse the mix and the same safety checks when measuring the approved adapter. The workload creates no live agent dependency or new permissions. | **Resolved but verification incomplete** · end-to-end semantic and model latency remains unmeasured; C8 |

## REC-MAINT-002

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Onboarding | Use the live tracker for status and gate decisions. Earlier walkthroughs and progress percentages remain available as historical evidence. | **Resolved and verified** · onboarding and historical pointers verified; C8 |
| Readiness test | The current reactor reproduced a 503 at the immediate post-reconnection assertion on native and Docker PostgreSQL. Track the timing separately from packaged startup and existing delivery evidence. The [readiness follow-up](../tasks/m4.md#rec-ops-002) verifies bounded recovery. | **Resolved and verified** · REC-OPS-002 recovery window fixed assertion; 173 unit/startup and 39 integration passed; C4 |
| Integration | The onboarding contract distinguishes the health-only packaged runtime from isolated business fixtures. Future provider and UI changes should update the verified paths and their evidence together. | **Resolved but verification incomplete** · SEM-001 onboarding and final evidence need paired verification; C8 |

## REC-ANL-002

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Relational decision | The fixed extract and replay yielded the same scenario outputs at each cutoff. Use the fixed extract as the control and confirm the sink and replay operator before enabling the independent Bronze group. | **Resolved and verified** · relational pilot and REC-ANL-001 independent group verified; C4 |
| Source facts | The operational v1 event lacks independent effective and recorded timestamps and full product attributes. Preserve unknowns and obtain additional facts only through an approved source. Keep the Bronze group and offsets separate from the operational projection. | **Outstanding technical debt** · event v1 lacks independent effective and recorded times; do not infer either; C4/C6 |
| Scenario and agent | The fixture shows arithmetic and feasibility. Its forecast and response inputs are synthetic. Future tools must resolve evidence, revalidate current eligibility, and distinguish total revenue, incremental revenue and contribution after marketing. [Pilot contracts](../pim-medallion-agent-pilot.md) | **Resolved but verification incomplete** · bounded Gold/PIM scenario passed; semantic metric definitions and external outage coverage pending; C4 |

## REC-ANL-001

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Delivery boundary | Bronze owns a separate database and group. Append-only receipts retain raw bytes and separate ingestion time. Replay leaves operational offsets alone. A failed sink write prevents Bronze offset progress. | **Resolved and verified** · independent receipt, offsets and write failure verified; C4 |
| Analytical use | A contiguous family sequence is evidence about observed source facts. Inspect partition coverage, rejected receipts, and source watermarks before claiming completeness. Future Silver uses the historical cutoff and PIM still decides current eligibility. | **Resolved but verification incomplete** · bounded cutoff works; publish grain/completeness and lineage claims with source checks; C6 |
| Operations | The verified adapter is lab-only. Assign the persistent sink/replay operator and approve retention before ongoing activation. [Implementation record](../tasks/m6.md#rec-anl-001) | **Deferred extension** · persistent analytics operator and retention outside disposable scope; C7 |

## REC-ANL-003

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Forecast evidence | The synthetic comparison has a fixed target population and separate hidden truth. Retain the per-seed exports and coverage before interpreting forecast lift. | **Resolved and verified** · frozen holdout, coverage and synthetic experiments recorded; C8 |
| Operations | The paired probe verified concurrent lab progress. Measure sustained contention with bounded-memory transforms before increasing scale. Preserve historical forecasts and revalidate current PIM authority before offering actionable plans. [Experiment record](../rec-anl-003-experiment.md) | **Deferred extension** · larger sustained contention and Tier 3 need fresh approval and evidence; C7 |

## REC-AI-004 and REC-ANL-004

| Area | Consequence and action | 30 Dec audit disposition |
| --- | --- | --- |
| Agent capabilities | The external registry currently infers mutation approval from tool names. Use explicit registration and server-side grants, then verify the exact analytical adapter offline before requesting activation. [Contract review](../rec-ai-004-analytics-contract-draft.md) | **Outstanding technical debt** · pinned default MCP adapter still infers mutation from names; isolate allowlisted profile; C5 |
| Gold model lineage | Keep both accepted experiments and connect model training to actual receipts under the follow-up. Bounded Gold lineage and broker replay passed. The external loopback verified actual PIM withholding, while deployment scope and live-provider decisions remain gated. Keep JavaScript as the default pending a future switch review. [Follow-up](../tasks/m6.md#rec-anl-004) | **Resolved and verified** · versioned Gold and broker replay accepted for bounded scope; C4 |

## Cross-workstream reconciliation

Use these entries to carry earlier decisions into the semantic architecture. Record both source revisions, approved contract revision, accountable reviewer, provider/consumer test results and remaining decision before closing a row. Historical task status and evidence remain in their original records.

| Reconciliation item | Origin and disposition | Evidence and next action | 30 Dec audit disposition |
| --- | --- | --- | --- |
| C1 · Exposure and errors | [DEC-06](../tasks/m0.md#rec-base-008), [REC-SEC-002](../tasks/m1.md#rec-sec-002). Retain containment. GraphQL supersedes fixed retrieval tools as the target composable read path. | Pinned client still maps route 404 to NOT_FOUND. Jointly verify disclosure, unavailability and no fallback. | **Cross-workstream incompatibility** · legacy transport treats unavailable route as unknown; C1 |
| C2 · Scope and identity | [REC-API-002](../tasks/m3.md#rec-api-002), [SEM-001](../semantic-workstream.md). Adapt known-ID fixture. | Analytics-only query tested locally. Review shared scope mapping and repeat connected Gold/PIM checks. | **Resolved but verification incomplete** · analytical-only root passed fixture; connected rerun blocked by Docker; C2 |
| C3 · Proposal versions and evidence | [REC-AI-002](../tasks/m3.md#rec-ai-002), [REC-AI-003](../tasks/m3.md#rec-ai-003), [REC-SEC-004](../tasks/m2.md#rec-sec-004). Retain authority and adapt fixture payload. | Bind real typed target, evidence and idempotency. Pair stale/deny/retry outcomes. | **Cross-workstream incompatibility** · fixture target/evidence shape is not native command contract; C3 |
| C4 · Gold time and eligibility | [REC-ANL-004](../tasks/m6.md#rec-anl-004), [REC-AI-004](../tasks/m5.md#rec-ai-004). Retain Gold and adapt provider semantics. | Source owners validate grain/lineage. Joint review of freshness, versions and hold disclosure. | **Resolved but verification incomplete** · real bounded hold proof, remaining freshness and disclosure checks; C4 |
| C5 · Planner, context and effects | [DEC-06](../tasks/m0.md#rec-base-008), [REC-AI-004](../tasks/m5.md#rec-ai-004). Retain one engine and adapt semantic profile. | Project lead prepares isolated work. AI integration teammate reviews and accepts engine and consumer changes. | **Outstanding technical debt** · hard-coded prompts and broad thread history in pinned agent; C5 |
| C6 · Semantic publication and conformance | [SEM-001](../semantic-workstream.md). Adapt synthetic manifests to reviewed publications. | Source owners validate meaning and scope. Close only after matched provider/consumer evidence. | **Outstanding technical debt** · source conformance remains. Isolated [binding permission drift fix](cross-workstream-audit.md#new-material-findings-and-immediate-compensation) passed. C6 |

[Detailed dispositions, ownership and acceptance](../semantic-convergence-reconciliation.md)

## Compensation closure visibility

The audit population is fixed at 118 historical rows. The counts reflect the current index after this increment. They distinguish proof of original implementation from paired architectural acceptance.

| Disposition | Count |
| --- | ---: |
| Resolved and verified | 55 |
| Resolved but awaiting verification | 44 |
| Superseded | 2 |
| Accepted trade-offs | 3 |
| Outstanding compensation | 4 |
| Blocking cross-workstream convergence | 6 |
| Deferred extensions | 4 |

The six blockers are consequence rows, including overlapping references to the same root cause. They are not six new tasks or six failed original acceptances. The 58 DONE statuses still describe their accepted original scopes. No audited row moved to closed on the strength of local adapter tests alone.

### Completed tasks with open downstream consequences

The following 42 completed tasks have at least one row awaiting paired evidence, compensation or compatibility review. Tasks may appear more than once. SEM-001, REC-AI-004 and the applicable downstream gates own the new evidence within their existing scope.

| Shared reference | Completed originating tasks |
| --- | --- |
| C1 | [REC-SEC-001](../tasks/m0.md#rec-sec-001), [REC-SEC-002](../tasks/m1.md#rec-sec-002), [REC-BASE-003](../tasks/m0.md#rec-base-003), [REC-DOM-001](../tasks/m2.md#rec-dom-001), [REC-BASE-006](../tasks/m0.md#rec-base-006), [REC-SEC-003](../tasks/m2.md#rec-sec-003), [REC-SEC-004](../tasks/m2.md#rec-sec-004), [REC-POL-001](../tasks/m2.md#rec-pol-001), [REC-API-001](../tasks/m3.md#rec-api-001), [REC-EVT-003](../tasks/m4.md#rec-evt-003), [REC-SAFE-001](../tasks/m4.md#rec-safe-001), [REC-OPS-002](../tasks/m4.md#rec-ops-002), [REC-OPS-003](../tasks/m4.md#rec-ops-003), [REC-TEST-003](../tasks/m4.md#rec-test-003) |
| C2 | [REC-DATA-003](../tasks/m1.md#rec-data-003), [REC-SEC-003](../tasks/m2.md#rec-sec-003), [REC-DOM-002](../tasks/m3.md#rec-dom-002), [REC-API-001](../tasks/m3.md#rec-api-001), [REC-API-002](../tasks/m3.md#rec-api-002) |
| C3 | [REC-BASE-004](../tasks/m0.md#rec-base-004), [REC-BASE-005](../tasks/m0.md#rec-base-005), [REC-DATA-005](../tasks/m2.md#rec-data-005), [REC-SEC-004](../tasks/m2.md#rec-sec-004), [REC-TAX-001](../tasks/m3.md#rec-tax-001), [REC-AI-001](../tasks/m3.md#rec-ai-001), [REC-AI-002](../tasks/m3.md#rec-ai-002), [REC-API-001](../tasks/m3.md#rec-api-001), [REC-AI-003](../tasks/m3.md#rec-ai-003), [REC-INT-002](../tasks/m3.md#rec-int-002), [REC-API-002](../tasks/m3.md#rec-api-002), [REC-TEST-002](../tasks/m3.md#rec-test-002) |
| C4 | [REC-DOM-001](../tasks/m2.md#rec-dom-001), [REC-BASE-006](../tasks/m0.md#rec-base-006), [REC-FIN-001](../tasks/m2.md#rec-fin-001), [REC-BASE-007](../tasks/m0.md#rec-base-007), [REC-EVT-001](../tasks/m3.md#rec-evt-001), [REC-HOLD-001](../tasks/m2.md#rec-hold-001), [REC-HOLD-002](../tasks/m2.md#rec-hold-002), [REC-POL-001](../tasks/m2.md#rec-pol-001), [REC-POL-002](../tasks/m2.md#rec-pol-002), [REC-DOM-002](../tasks/m3.md#rec-dom-002), [REC-EVT-002](../tasks/m3.md#rec-evt-002), [REC-EVT-003](../tasks/m4.md#rec-evt-003), [REC-READ-001](../tasks/m4.md#rec-read-001), [REC-SAFE-001](../tasks/m4.md#rec-safe-001), [REC-OPS-003](../tasks/m4.md#rec-ops-003), [REC-TEST-003](../tasks/m4.md#rec-test-003), [REC-ANL-002](../tasks/m6.md#rec-anl-002) |
| C5 | [REC-BASE-008](../tasks/m0.md#rec-base-008) |
| C6 | [REC-BASE-002](../tasks/m0.md#rec-base-002), [REC-ANL-002](../tasks/m6.md#rec-anl-002), [REC-ANL-001](../tasks/m6.md#rec-anl-001) |
| C8 | [REC-BASE-012](../tasks/m0.md#rec-base-012), [REC-BASE-002](../tasks/m0.md#rec-base-002), [REC-BASE-009](../tasks/m0.md#rec-base-009), [REC-TEST-004](../tasks/m5.md#rec-test-004), [REC-MAINT-002](../tasks/m5.md#rec-maint-002) |

### 30 Dec compensation checkpoint

- **C1/C2 and C3:** The [shared contract package](../semantic-shared-contract-review.md) is ready for joint review. The isolated native proposal adapter now forwards the exact target, evidence, typed diff and idempotency key to the existing test-only PIM route. Local tests passed. An opt-in native PostgreSQL test hook is staged. The live tracker is unchanged.
- **C4:** The analytical loopback client now projects a validated exact version, authorized SKU, fractional units, target timestamp, freshness and opaque evidence. The local checks passed. The revised real-provider run remains unverified.
- **C5/C8:** The review package records the pinned consumer handoff and context-budget proof expected. Spring AI integration follows shared acceptance and native-provider verification. Joint deterministic acceptance and matched live evaluation remain gated.

## SEM-001 acceptance scope

This matrix scopes the six convergence blockers, four compensation rows and 44 verification rows to the integrated [SEM-001 acceptance checkpoints](../semantic-workstream.md#integrated-sem-001-acceptance). It does not create new tasks. 40 rows are required, 9 are required for their selected boundary only, and 5 can remain open. The originating evidence and authority remain in the rows above. A required row can be covered by one shared verification run.

| Origin and consequence | Reference | SEM-001 applicability | Compensation and evidence | Latest closure state |
| --- | --- | --- | --- | --- |
| REC-SEC-001 · AI integration | C1 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback | Additional technical verification |
| REC-SEC-002 · AI integration | C1 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback | Additional technical verification · convergence blocker |
| REC-BASE-003 · AI integration | C1 | Selected boundary only | Verify only the selected lab fields, grants and behavior; wider adoption stays open | Additional technical verification |
| REC-DATA-003 · AI integration | C2 | Selected boundary only | Verify only the selected lab fields, grants and behavior; wider adoption stays open | Verified for selected profile |
| REC-BASE-012 · PIM and AI scope | C8 | Outside acceptance | Retain as separate downstream obligation | Outside SEM-001 |
| REC-BASE-002 · PIM and agent scope | C6/C8 | Selected boundary only | Verify only the selected lab fields, grants and behavior; wider adoption stays open | Source-owner validation |
| REC-BASE-004 · PIM and agent authority | C3 | Required | PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification |
| REC-BASE-005 · Agent | C3 | Required | PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification |
| REC-DATA-005 · AI consumer | C3 | Required | PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification |
| REC-DOM-001 · AI integration | C1/C4 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback / Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-BASE-006 · AI and consumer visibility | C1/C4 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback / Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-FIN-001 · Agent integration | C4 | Selected boundary only | Verify only the selected lab fields, grants and behavior; wider adoption stays open | Verified for selected profile |
| REC-BASE-007 · Agent and analytics | C4 | Required | Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-BASE-008 · Agent runtime | C5 | Required | Separate AI-owned profile work required; deterministic pinned executor and budget | AI integration lead acceptance |
| REC-EVT-001 · Agent | C4 | Required | Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Source-owner validation |
| REC-SEC-003 · AI and future transports | C1/C2 | Selected boundary only | Verify only the selected lab fields, grants and behavior; wider adoption stays open | Additional technical verification |
| REC-BASE-009 · AI and research | C8 | Outside acceptance | Retain as separate downstream obligation | Outside SEM-001 |
| REC-SEC-004 · Audit and operations | C1/C3 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback / PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification |
| REC-SEC-004 · AI and consumer | C1/C3 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback / PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification · convergence blocker |
| REC-HOLD-001 · AI and channel | C4 | Required | Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-HOLD-002 · Agent and channel | C4 | Required | Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-POL-001 · Agent and downstream | C1/C4 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback / Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-POL-002 · Agent and downstream | C4 | Required | Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-TAX-001 · AI integration | C3 | Required | PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification |
| REC-DOM-002 · AI integration | C2/C4 | Required | Direct scoped binding and paired provider/consumer; exact identities and grants / Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-AI-001 · AI integration | C3 | Required | PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification |
| REC-AI-002 · Semantic layer and agent | C3 | Required | PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | AI integration lead acceptance |
| REC-API-001 · Provider acceptance | C1/C3 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback / PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification |
| REC-API-001 · Semantic layer and agent | C2/C3 | Required | Direct scoped binding and paired provider/consumer; exact identities and grants / PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | AI integration lead acceptance |
| REC-AI-003 · Caller and semantic layer | C3 | Required | PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification |
| REC-EVT-002 · Projection and agent | C4 | Selected boundary only | Verify only the selected lab fields, grants and behavior; wider adoption stays open | Source-owner validation |
| REC-EVT-003 · Agent and projection | C1/C4 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback / Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-READ-001 · Availability and agent | C4 | Required | Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-SAFE-001 · Exposure | C1/C4 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback / Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-OPS-002 · Agent behavior | C1 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback | Additional technical verification |
| REC-OPS-002 · Estimated work when the agent arrives | C1 | Outside acceptance | Retain as separate downstream obligation | Outside SEM-001 |
| REC-OPS-003 · Agent integration | C1/C4 | Selected boundary only | Verify only the selected lab fields, grants and behavior; wider adoption stays open | Additional technical verification |
| REC-INT-002 · AI handoff | C3 | Selected boundary only | Verify only the selected lab fields, grants and behavior; wider adoption stays open | AI integration lead acceptance |
| REC-API-002 · Scope and versions | C2 | Required | Direct scoped binding and paired provider/consumer; exact identities and grants | Verified for selected profile |
| REC-API-002 · AI handoff | C2/C3 | Required | Direct scoped binding and paired provider/consumer; exact identities and grants / PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | AI integration lead acceptance |
| REC-TEST-002 · Agent and steward handoff | C3 | Required | PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification |
| REC-TEST-003 · AI integration | C1/C4 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback / Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-TEST-004 · Agent integration | C8 | Outside acceptance | Retain as separate downstream obligation | Outside SEM-001 |
| REC-MAINT-002 · Integration | C8 | Outside acceptance | Retain as separate downstream obligation | Outside SEM-001 |
| REC-ANL-002 · Source facts | C4/C6 | Selected boundary only | Verify only the selected lab fields, grants and behavior; wider adoption stays open | Verified for selected profile |
| REC-ANL-002 · Scenario and agent | C4 | Required | Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Additional technical verification |
| REC-ANL-001 · Analytical use | C6 | Required | SEM-001 publication plus source-owner verification against actual provider | Source-owner validation |
| REC-AI-004 and REC-ANL-004 · Agent capabilities | C5 | Required | Separate AI-owned profile work required; deterministic pinned executor and budget | AI integration lead acceptance |
| SEM-001 shared reconciliation · C1 · Exposure and errors | C1 | Required | Shared contract and semantic consumer; pinned route/error/denial and no fallback | Additional technical verification · convergence blocker |
| SEM-001 shared reconciliation · C2 · Scope and identity | C2 | Required | Direct scoped binding and paired provider/consumer; exact identities and grants | Verified for selected profile |
| SEM-001 shared reconciliation · C3 · Proposal versions and evidence | C3 | Required | PIM native proposal plus AI adapter; replay, stale target, typed evidence and human review | Additional technical verification |
| SEM-001 shared reconciliation · C4 · Gold time and eligibility | C4 | Required | Gold/PIM paired verification; exact forecast, lineage and fresh current authority | Verified for selected profile |
| SEM-001 shared reconciliation · C5 · Planner, context and effects | C5 | Required | Separate AI-owned profile work required; deterministic pinned executor and budget | AI integration lead acceptance · convergence blocker |
| SEM-001 shared reconciliation · C6 · Semantic publication and conformance | C6 | Required | SEM-001 publication plus source-owner verification against actual provider | Source-owner validation · convergence blocker |

The previously verified C6 metadata grant/coordinate fix remains verified at isolated publication scope. Verified at the selected profile: C2 analytical-only access, C3 native discovery and exact proposal replay, and C4 exact Gold read plus current PIM hold. The same pinned deterministic Spring AI engine passed the operational profile and both eligibility phases on disposable PostgreSQL 16.6 and embedded Kafka. [Joint-run evidence](../evidence/sem-001-integrated-compensation.txt). This resolves the tested adapter behaviors. Broader row closure, forced fault parity, source-owner validation and joint sign-off remain outstanding. No open row closes without the evidence stated in the workstream record and applicable owner acceptance.


### Connected-run closure rollup

The first summary above preserves the original audit dispositions. The row-level state here tracks SEM-001 closure against later evidence. Each row has one primary next checkpoint. The convergence blocker flag overlaps those checkpoints. Verification applies only to the stated lab profile and does not waive downstream review.

| Latest primary state | Rows |
| --- | ---: |
| Additional technical verification | 31 |
| Verified for selected profile | 6 |
| Outside SEM-001 | 5 |
| Source-owner validation | 5 |
| AI integration lead acceptance | 7 |

The blocker flags reduce to three decisions: C1/C4 paired failure and disclosure checks, C6 source-owner approval of published semantics, and C5 AI integration lead acceptance of the pinned profile and context controls. The C3 proposal replay sub-obligation is resolved and verified in the selected profile, including materially changed authorized evidence and the native actor/key boundary. Other C3 outcomes retain their row-level checks. [Replay evidence and closure](../semantic-workstream.md#proposal-replay-closure-evidence). General provider adoption, retained-data cutover and live evaluation remain separate. [Handoff and acceptance gates](../semantic-workstream.md#final-deterministic-handoff)

## Track A verification routing

| Originating consequence | Shared evidence and remaining verification |
| --- | --- |
| REC-SEC-001 · AI integration | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off |
| REC-SEC-002 · AI integration | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off |
| REC-BASE-003 · AI integration | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off |
| REC-BASE-004 · PIM and agent authority | proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| REC-BASE-005 · Agent | proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| REC-DATA-005 · AI consumer | proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| REC-DOM-001 · AI integration | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-BASE-006 · AI and consumer visibility | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-BASE-007 · Agent and analytics | Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-SEC-003 · AI and future transports | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / identity: actual scoped GraphQL + Gold/PIM grants; repeat connected independently |
| REC-SEC-004 · Audit and operations | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| REC-SEC-004 · AI and consumer | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| REC-HOLD-001 · AI and channel | Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-HOLD-002 · Agent and channel | Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-POL-001 · Agent and downstream | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-POL-002 · Agent and downstream | Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-TAX-001 · AI integration | proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| REC-DOM-002 · AI integration | identity: actual scoped GraphQL + Gold/PIM grants; repeat connected independently / Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-AI-001 · AI integration | proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| REC-API-001 · Provider acceptance | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| REC-AI-003 · Caller and semantic layer | proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| REC-EVT-003 · Agent and projection | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-READ-001 · Availability and agent | Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-SAFE-001 · Exposure | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-OPS-002 · Agent behavior | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off |
| REC-OPS-003 · Agent integration | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-TEST-002 · Agent and steward handoff | proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| REC-TEST-003 · AI integration | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off / Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| REC-ANL-002 · Scenario and agent | Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |
| SEM-001 shared reconciliation · C1 · Exposure and errors | failure and disclosure: pinned consumer plus denied/unavailable provider; synthetic checks independent of sign-off |
| SEM-001 shared reconciliation · C3 · Proposal versions and evidence | proposal: native PostgreSQL + pinned replay; residual stale/evidence/deny parity as applicable |
| SEM-001 shared reconciliation · C4 · Gold time and eligibility | Gold/PIM: signed connected hold and exact version; add residual freshness/outage parity |

No separate compensation tasks were opened. Provider regressions can run under the existing lab without Track C sign-off. Permanent runtime changes, cross-repository acceptance and evaluation cannot be inferred from those runs. [Track B source decisions](../semantic-workstream.md#tracks-a-and-b) · [Track C handoff](../semantic-shared-contract-review.md#track-c-handoff-for-the-ai-integration-teammate)

## Task index

### M0

| Task | Title | Consequences |
| --- | --- | --- |
| [REC-BASE-001](../tasks/m0.md#rec-base-001) | Pin and compare the recovery baseline | Resolved and verified · Baseline capture is historical; pin both checkouts for shared verification · [Audit](cross-workstream-audit.md) |
| [REC-BASE-002](../tasks/m0.md#rec-base-002) | Approve the recovery scope and historical obligations | [DEC-01 complete](#rec-base-002) |
| [REC-BASE-003](../tasks/m0.md#rec-base-003) | Agree compatibility, data handling and rollback ownership | [Disposable lab scope decided](#rec-base-003) |
| [REC-BASE-004](../tasks/m0.md#rec-base-004) | Pin domain ownership, field authority and intake boundary | [DEC-02 approved](#rec-base-004) |
| [REC-BASE-005](../tasks/m0.md#rec-base-005) | Decide family, SKU and release version semantics | [Version semantics approved](#rec-base-005) |
| [REC-BASE-006](../tasks/m0.md#rec-base-006) | Decide scoped holds, eligibility and recall ordering | [DEC-04 approved, implementation gated](#rec-base-006) |
| [REC-BASE-007](../tasks/m0.md#rec-base-007) | Choose consumer, delivery guarantees and deployment shape | [DEC-05 approved](#rec-base-007) |
| [REC-BASE-008](../tasks/m0.md#rec-base-008) | Choose agent runtime, steward interface and extension scope | [DEC-06 approved](#rec-base-008) |
| [REC-BASE-009](../tasks/m0.md#rec-base-009) | Approve thesis evaluation protocol and acceptance thresholds | [Evaluation protocol approved](#rec-base-009) |
| [REC-SEC-001](../tasks/m0.md#rec-sec-001) | Record and contain unsafe exposure during recovery | [Decision recorded, runtime checks open](#rec-sec-001) |
| [REC-BASE-010](../tasks/m0.md#rec-base-010) | Trace enabled commands, workers and contract users | Resolved and verified · Activation inventory is a snapshot; repeat for an approved semantic profile · [Audit](cross-workstream-audit.md) |
| [REC-BASE-012](../tasks/m0.md#rec-base-012) | Recover the business baseline referenced by the project charter | [Owner selected v0.2 baseline](#rec-base-012) |

### M1

| Task | Title | Consequences |
| --- | --- | --- |
| [REC-OPS-001](../tasks/m1.md#rec-ops-001) | Make the isolated runtime and build reproducible | Resolved and verified · Pinned disposable entry point is independent of Spring AI · [Audit](cross-workstream-audit.md) |
| [REC-TEST-001](../tasks/m1.md#rec-test-001) | Require a real PostgreSQL CI verification lane | Resolved and verified · Preserve required PostgreSQL lane; Node checks are additional · [Audit](cross-workstream-audit.md) |
| [REC-DATA-001](../tasks/m1.md#rec-data-001) | Restore saved Catalog families and variants without replaying commands | Resolved and verified · Persisted identity restoration supplies stable scope references · [Audit](cross-workstream-audit.md) |
| [REC-DATA-002](../tasks/m1.md#rec-data-002) | Round-trip typed attributes, legacy masks and child metadata | Resolved and verified · Typed JSONB round trip informs semantic units and precision · [Audit](cross-workstream-audit.md) |
| [REC-DATA-003](../tasks/m1.md#rec-data-003) | Verify fresh PostgreSQL boot for the disposable lab | [Fresh-boot gate satisfied](#rec-data-003) |
| [REC-SEC-002](../tasks/m1.md#rec-sec-002) | Enforce internal-only or disabled recovery profile | [PIM isolation complete, REST repair deferred](#rec-sec-002) |

### M2

| Task | Title | Consequences |
| --- | --- | --- |
| [REC-DATA-004](../tasks/m2.md#rec-data-004) | Measure Catalog write races and graph cost | Resolved and verified · Reproducible race findings fed the verified write guard · [Audit](cross-workstream-audit.md) |
| [REC-DATA-005](../tasks/m2.md#rec-data-005) | Prevent lost aggregate updates and surface commit conflicts | [Write guard verified](#rec-data-005) |
| [REC-DOM-001](../tasks/m2.md#rec-dom-001) | Guard family and SKU authoring and activation transitions | [Verified in isolated lab](#rec-dom-001) |
| [REC-SEC-003](../tasks/m2.md#rec-sec-003) | Authenticate human and machine actors | [JWT fixture and Keycloak verified](#rec-sec-003) |
| [REC-SEC-004](../tasks/m2.md#rec-sec-004) | Enforce command permissions and attributable decisions | [PIM lab authorization verified](#rec-sec-004) |
| [REC-ARCH-001](../tasks/m2.md#rec-arch-001) | Replace private Catalog and Taxonomy reads with published ports | [Catalog and Taxonomy owner reads verified](#rec-arch-001) |
| [REC-ARCH-002](../tasks/m2.md#rec-arch-002) | Enforce real module and schema ownership in CI | [CI guardrails verified](#rec-arch-002) |
| [REC-HOLD-001](../tasks/m2.md#rec-hold-001) | Persist hold reasons through placement and restoration | [PostgreSQL hold repair verified](#rec-hold-001) |
| [REC-HOLD-002](../tasks/m2.md#rec-hold-002) | Identify scoped holds and authorize exact clearance | [Scoped hold and clearance verified](#rec-hold-002) |
| [REC-POL-001](../tasks/m2.md#rec-pol-001) | Evaluate one authoritative scoped policy for revisions and release | [Guarded policy commands verified](#rec-pol-001) |
| [REC-POL-002](../tasks/m2.md#rec-pol-002) | Invalidate stale clearance and recheck holds at release | [Schema and hold freshness verified](#rec-pol-002) |
| [REC-TAX-002](../tasks/m2.md#rec-tax-002) | Maintain or deliberately restrict category hierarchy mutations | [Hierarchy repair verified](#rec-tax-002) |
| [REC-FIN-001](../tasks/m2.md#rec-fin-001) | Align active product-owned logistics and commercial attributes | [Ownership repair verified](#rec-fin-001) |

### M3

| Task | Title | Consequences |
| --- | --- | --- |
| [REC-TAX-001](../tasks/m3.md#rec-tax-001) | Publish immutable category schemas and validate typed values | [Verified internal schema versions](#rec-tax-001) |
| [REC-INT-001](../tasks/m3.md#rec-int-001) | Stage raw supplier evidence and quarantine invalid records | [PIM lab verified](#rec-int-001) |
| [REC-INT-002](../tasks/m3.md#rec-int-002) | Promote validated staged facts to a governed Catalog draft | [Isolated lineage verified](#rec-int-002) |
| [REC-AI-001](../tasks/m3.md#rec-ai-001) | Persist typed revision-bound proposals and evidence | [Loopback provider verified](#rec-ai-001) |
| [REC-AI-002](../tasks/m3.md#rec-ai-002) | Enforce protected-field precedence and attributable review | [PIM review verified](#rec-ai-002) |
| [REC-AI-003](../tasks/m3.md#rec-ai-003) | Make stale or repeated promotion conflict atomically | [PIM draft promotion verified](#rec-ai-003) |
| [REC-DOM-002](../tasks/m3.md#rec-dom-002) | Persist immutable releases and exact family/SKU history | [PIM lab verified](#rec-dom-002) |
| [REC-EVT-001](../tasks/m3.md#rec-evt-001) | Specify public event facts, identity and ordering | [Approved v1 contract](#rec-evt-001) |
| [REC-EVT-002](../tasks/m3.md#rec-evt-002) | Commit release, restriction and covered event rows atomically | [PIM outbox verified](#rec-evt-002) |
| [REC-API-001](../tasks/m3.md#rec-api-001) | Reconcile enabled HTTP contracts and domain error responses | [Packaged readiness accepted](#rec-api-001) |
| [REC-API-002](../tasks/m3.md#rec-api-002) | Expose scoped product, proposal and historical release discovery | [Isolated discovery verified](#rec-api-002) |
| [REC-TEST-002](../tasks/m3.md#rec-test-002) | Prove supplier-to-release through the governed API | [Signed lab journey verified](#rec-test-002) |

### M4

| Task | Title | Consequences |
| --- | --- | --- |
| [REC-EVT-003](../tasks/m4.md#rec-evt-003) | Deliver outbox rows through one acknowledged recovery path | [Isolated relay verified](#rec-evt-003) |
| [REC-EVT-004](../tasks/m4.md#rec-evt-004) | Provision message routing and independent subscription identities | [Verified isolated Kafka routing](#rec-evt-004) |
| [REC-EVT-005](../tasks/m4.md#rec-evt-005) | Commit consumer receipt and effect together | [Transactional channel consumer verified](#rec-evt-005) |
| [REC-READ-001](../tasks/m4.md#rec-read-001) | Persist one downstream projection or Bronze receipt with a cursor | [Relational projection verified](#rec-read-001) |
| [REC-READ-002](../tasks/m4.md#rec-read-002) | Rebuild downstream state and reconcile from a watermark | [Checkpoint rebuild verified](#rec-read-002) |
| [REC-SAFE-001](../tasks/m4.md#rec-safe-001) | Prevent stale or unknown downstream eligibility from becoming available | [Isolated authority check verified](#rec-safe-001) |
| [REC-OPS-002](../tasks/m4.md#rec-ops-002) | Expose readiness, lag, failed messages and bounded dependency behavior | [Internal metrics and approved operator command](#rec-ops-002) |
| [REC-OPS-003](../tasks/m4.md#rec-ops-003) | Rehearse deployment, backup restore and read-side recovery | [Synthetic rehearsal verified](#rec-ops-003) |
| [REC-TEST-003](../tasks/m4.md#rec-test-003) | Prove full delivery and recovery against PostgreSQL and Kafka | [Selected lab delivery and recovery verified](#rec-test-003) |

### M5

| Task | Title | Consequences |
| --- | --- | --- |
| [REC-UI-001](../tasks/m5.md#rec-ui-001) | Demonstrate one steward journey using the approved interface | Implementation pending · Producer fixtures exist; agree steward/semantic consumer DTO · C3/C8 · [Audit](cross-workstream-audit.md) |
| [REC-AI-004](../tasks/m5.md#rec-ai-004) | Connect the approved external agent runtime when selected | [Contract preparation](#rec-ai-004-and-rec-anl-004) |
| [REC-TEST-004](../tasks/m5.md#rec-test-004) | Measure accepted lab workload and resource envelope | [DEC-08 lab measured](#rec-test-004) |
| [REC-RES-001](../tasks/m5.md#rec-res-001) | Evaluate agent understanding and recovery with matched safeguards | Evaluation pending · Protocol and backend exist; matched study pending · C8 · [Audit](cross-workstream-audit.md) |
| [REC-RES-002](../tasks/m5.md#rec-res-002) | Compare human-only and AI-assisted steward outcomes | Evaluation pending · Evaluation protocol exists; steward comparison pending · C8 · [Audit](cross-workstream-audit.md) |
| [REC-DATA-006](../tasks/m5.md#rec-data-006) | Cut over working data, contracts and retained release history safely | DONE for the owner-approved fresh-start scope · Four PostgreSQL 16.6 preflight checks passed · Retained migration, restore and consumer cutover require separate approval and evidence · C7 · [Audit](cross-workstream-audit.md) |
| [REC-MAINT-001](../tasks/m5.md#rec-maint-001) | Retire superseded relay, state and adapter paths after cutover | Inventory ready for owner review · Preserve pinned agent reads and semantic/Gold contracts · Direct Catalog launcher retired and packaged profiles verified · Parser registration awaits deployed caller confirmation and separate approval · Outbox, relay, sweeper, commercial projector and Elasticsearch remain pending cutover evidence · [Retirement docket](../tasks/m5.md#rec-maint-001) |
| [REC-MAINT-002](../tasks/m5.md#rec-maint-002) | Align onboarding and historical progress references with verified behavior | [Onboarding and historical links verified](#rec-maint-002) |
| [REC-SEC-005](../tasks/m5.md#rec-sec-005) | Verify safe exposure of the approved recovery slice | Outstanding technical debt · Final exposure acceptance still blocked on declared prerequisites · C1 · [Audit](cross-workstream-audit.md) |
| [REC-BASE-011](../tasks/m5.md#rec-base-011) | Accept resumption of normal feature development | Outstanding technical debt · Need applicable SEC-005 and research evidence before closure · C8 · [Audit](cross-workstream-audit.md) |

### M6

| Task | Title | Consequences |
| --- | --- | --- |
| [REC-SAFE-002](../tasks/m6.md#rec-safe-002) | Deliver retained recall QoS and external PONR interoperability | DONE for synthetic digital withdrawal · Live provider exact-identity withdrawal and authoritative confirmation, recall timing, physical handoff and reinstatement require separate approval · Semantic publication, authorized Medallion facts and AI consumer verification remain owned downstream outside SEM-001 · [Closure evidence](../tasks/m6.md#rec-safe-002) |
| [REC-BND-001](../tasks/m6.md#rec-bnd-001) | Repair bundle cascade SQL and bound parent updates | DONE for synthetic lab · Catalog owns bundle composition and derived blocker progress, Compliance retains direct hold authority · REC-SAFE-003 owns authoritative availability, composition changes and cache verification before exposure · Semantic publication requires Catalog and Compliance source-owner review, scoped disclosure and AI integration lead review · [Closure evidence](../tasks/m6.md#rec-bnd-001) |
| [REC-SAFE-003](../tasks/m6.md#rec-safe-003) | Enforce authoritative bundle masking and optional cache hydration | DONE for verified PostgreSQL synthetic bundle eligibility · Catalog, Compliance and Syndication own future publication and consumer correctness · GraphQL or AI exposure requires scoped disclosure and consumer review outside SEM-001 · Redis, storefront exposure and ATP remain gated · [Closure](../tasks/m6.md#rec-safe-003) |
| [REC-CHAN-001](../tasks/m6.md#rec-chan-001) | Bind marketplace feedback to exact submitted release and channel | DONE for synthetic attempt feedback · Channel owns exact attempt/outcome, Catalog and Compliance retain release and eligibility · Future GraphQL, authorized Bronze receipt and AI consumption require source-owner validation, scoped disclosure and consumer verification outside SEM-001 and completed analytics tasks · Live sender under separate activation · [Closure evidence](../tasks/m6.md#rec-chan-001) |
| [REC-CHAN-002](../tasks/m6.md#rec-chan-002) | Integrate external price and stock into durable readiness | DONE for synthetic commerce · ERP/OMS retain source authority, Channel owns versioned observations and decision evidence · REC-CHAN-003 must recheck current exact-release authority before delivery · Future semantic, Bronze/Silver/Gold and AI bindings require source-owner validation, scoped disclosure and consumer verification outside SEM-001 · [Closure evidence](../tasks/m6.md#rec-chan-002) |
| [REC-CHAN-003](../tasks/m6.md#rec-chan-003) | Make embargo, outbound delivery and cache invalidation durable | DONE for synthetic dispatch · Original-request reconciliation and provider idempotency required for live use · Post-effect withdrawal and recall remain REC-SAFE-002 obligations · Cache infrastructure, bundle ATP, semantic publication, authorized Bronze ingestion and AI consumer verification require separate decisions · [Closure evidence](../tasks/m6.md#rec-chan-003) |
| [REC-DAM-001](../tasks/m6.md#rec-dam-001) | Restore asset identity and license state across storage and scans | DONE for metadata-only rights · Date-based authority survives notice failures · Review semantic definitions and scoped evidence before exposure · [Shared campaign](../dam-campaign-demonstration.md) |
| [REC-DAM-002](../tasks/m6.md#rec-dam-002) | Carry stable licensed asset IDs into Catalog release and expiry | DONE for synthetic Orchard release references · Required primary loss withholds campaign readiness, optional loss withholds the asset · Current rights and historical evidence remain separate · Future external image reconciliation, semantic disclosure and AI consumer verification require owner review outside SEM-001 · [Shared campaign](../dam-campaign-demonstration.md#dam-002-campaign-composition-and-dam-003-handoff) |
| [REC-DAM-003](../tasks/m6.md#rec-dam-003) | Align binary storage and truthful rendition processing | Synthetic private binary, rendition, digest, recovery and authorized retrieval verified · DAM and delivery owners retain private-provider cutover, eventual orphan checks and external asset reconciliation · DAM, Catalog, Localization, Compliance and Channel owners approve scoped semantic definitions and evidence disclosure before AI integration lead verifies the pinned consumer · [Evidence and bindings](../dam-campaign-demonstration.md#dam-003-private-binary-implementation) |
| [REC-LOC-001](../tasks/m6.md#rec-loc-001) | Restore regional items and release one locale override reliably | DONE for synthetic vi-VN · Persist exact release, locale rule and regional version with separate review evidence · Catalog/Taxonomy retain canonical attributes and Compliance retains current authority · Future semantic publication, field visibility, downstream transport and AI consumer verification require separate review outside SEM-001 · [Closure evidence](../tasks/m6.md#rec-loc-001) |
| [REC-FIN-002](../tasks/m6.md#rec-fin-002) | Verify temporal financial and logistics history under concurrency | Resolved and verified for fresh schema. Overlap rejection and effective-time boundaries do not imply recorded-as-of history. Retained installation needs approved overlap reconciliation and migration. [Evidence](../tasks/m6.md#rec-fin-002) |
| [REC-REL-001](../tasks/m6.md#rec-rel-001) | Define and add approved merchandising relationships | DONE for synthetic Accessory and curated Alternative · Catalog retains advisory relationship history, Compliance and Channel retain current endpoint authority · Future semantic publication requires Catalog, Compliance and Channel validation, scoped disclosure and AI integration consumer verification outside SEM-001 · Cross-sell, Upgrade and production exposure require separate approval · [Closure evidence](../tasks/m6.md#rec-rel-001) |
| [REC-ANL-001](../tasks/m6.md#rec-anl-001) | Add independent Bronze ingestion for an approved additional analytics consumer | [Synthetic delivery and replay verified](#rec-anl-001) |
| [REC-ANL-002](../tasks/m6.md#rec-anl-002) | Assess larger analytics, search and deployment only against measured needs | [Relational assessment verified](#rec-anl-002) |
| [REC-INT-003](../tasks/m6.md#rec-int-003) | Version and review reusable supplier mappings if retained | DONE for the synthetic lab · Retain reviewed mapping versions and raw provenance · Future supplier and mapping publication requires scoped metadata, disclosure and owner review outside SEM-001 · Commercial onboarding requires separate authorization · [Closure evidence](../tasks/m6.md#rec-int-003) |
| [REC-ANL-003](../tasks/m6.md#rec-anl-003) | Validate forecasting and decision support if retained | [Forecast and connected lab consequences](#rec-anl-003) |
| [REC-ANL-004](../tasks/m6.md#rec-anl-004) | Integrate versioned forecast models into Bronze-to-Gold | [Gold model lineage](#rec-ai-004-and-rec-anl-004) |

The final targeted checkpoint closes the shared C4 Gold freshness/hold row for the selected profile. The connected provider and pinned executor both preserved the exact historical forecast and returned STALE for the expired scenario even though current PIM eligibility was ELIGIBLE. [Verification evidence](../evidence/sem-001-integrated-compensation.txt). The timeout/disclosure parity and source approvals remain separately assigned.
