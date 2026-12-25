# PIM and AI integration recovery handoff

Prepared 14 December 2026 for the two-person project team. The inventory reflects the master tracker on that date, with `phase1_DDD_PIM` at `9b2a904` as the repository reference.

## What we are agreeing to

**Recovery comes first.** Finish the approved remediation scope and reach the `REC-BASE-011` decision before resuming normal feature development. All 78 tracker tasks appear in the inventory below, including completed work and the 16 deferred M6 tasks. Deferred work becomes a recovery obligation only after an explicit scope decision and the applicable gates. Tonight's agent restructuring discussion is preparation for that decision process. Record ideas, impacts and questions while keeping implementation within approved remediation. [Resumption gate](remediation-tracker.md#rec-base-011) · [Deferred scope](remediation-tracker.md#20-deferred-and-future-development-backlog)

The **PIM lead** owns the PIM workstream and has the final say on team scope, product behavior, shared contracts, consequential design choices, and acceptance. The **AI integration lead** owns the agent workstream and leads the technical investigation and proposals on that side. Both can make routine implementation choices within the agreed boundary. The PIM lead records the team decision after consulting the AI integration lead and obtaining any acceptance the tracker reserves for a supervisor, data owner, consumer owner, or operator. A work lead owns execution and evidence for a task. Approval authority follows the decision record. [Decision authority and required outputs](remediation-tracker.md#19-architectural-decision-backlog)

### Which file to use

| Question | Where to go |
| --- | --- |
| What should I work on, who should I involve, and what do I hand over? | Start here. Lead assignments in the inventory are proposed working assignments based on the agreed PIM and AI integration split. |
| Can I start this task, and what is its official status? | Open its row in the [master remediation tracker](remediation-tracker.md#8-master-task-index). Use its hard prerequisites, current status, decisions, and milestone gates. Treat the master tracker as read-only during team coordination and raise corrections with the PIM lead. |
| What do I build or investigate, and how do I prove it? | Open the linked task specification. Read **Scope and objective**, **Decision authority and external inputs**, **Acceptance evidence**, and **Implementation record**. Keep execution results and evidence in that record or the linked PR. |
| What did we actually authorize? | Use the attributable decision or approved requirement referenced by the task. Capture the chosen option, rejected alternatives, rationale, scope, approver, and verification. A discussion note can carry an open proposal. |

## How we divide the work

| Workstream | Lead | Responsibility |
| --- | --- | --- |
| PIM core and runtime | PIM | Catalog and Taxonomy behavior, migrations, persistence, permissions, holds, eligibility, versioning, release history, PIM APIs and outbox, plus PostgreSQL/Kafka verification. Server-side proposal storage, review and promotion stay here, including `REC-AI-001`–`003`. |
| AI integration and evaluation | AI integration | Agent adapter and tool schemas, mapping and fallback behavior, synthetic contract fixtures, demo scenarios and evaluation. Lead external agent integration only if selected under DEC-06 and its gates pass. Confirm how the agent responds to the PIM outcomes the team approves. |
| Shared contracts, rollout and evidence | One lead per task, both review | HTTP/tool payloads and errors, identities and versions, authorization and visibility, fixture expectations, downstream integration, switches, and rollback. The inventory names a proposed lead for each task. |

Suggested handoff for every shared change:

1. The person proposing it identifies the affected task IDs, contract surface, and an example of the old and proposed behavior. They flag any change to permissions, visible fields, error semantics, compatibility, or data retention.
2. The other person checks impact in their repository. PIM identifies the approved behavior and server-side constraints. AI integration identifies tool, mapping, fallback, and evaluation changes. Bring changes to the shared contract or recovery scope to the PIM lead for a decision.
3. Both pin the PIM and agent commit or fixture versions and agree on one positive and one negative example before wiring the real integration. Use the same fixture and expected outcome in the PIM provider check and the agent consumer check. Add checks for additional applicable cases from the task.
4. Each lead records observed results, including failures and skips. A consumer fixture is useful for preparing the agent while PIM is blocked. Full acceptance still uses the actual PostgreSQL, Kafka, or end-to-end path where the task requires it.

For example, let PIM decide whether a held SKU can expose product fields. The AI integration lead tests what the agent says after receiving that outcome, including whether it repeats old details from the same conversation. If the AI integration lead wants separate responses for missing and withheld SKUs, bring that as a visibility decision before changing the tool contract. For proposal work, agree on the target revision and schema version and the expected stale-request response. PIM enforces the version and authority rules. The agent surfaces the conflict for review. [PIM–agent contract examples](../pim-agent-integration-readiness.md#proposed-tool-contracts) · [Governed proposal and API tasks](tasks/m3.md)

## First work to coordinate

At this snapshot the tracker records **7 DONE, 1 READY, 45 BLOCKED, 9 NOT_STARTED, and 16 DEFERRED**. The 55 unfinished M0–M5 tasks include work awaiting an owner decision or prior deliveries. Check the live tracker prerequisites before starting an assigned task. Use this short list to choose preparation with immediate value.

| PIM lead | AI integration lead | Result you can review together |
| --- | --- | --- |
| Bring `REC-SEC-001` to an exposure decision using the completed `REC-BASE-010` inventory. This is the only row currently marked READY and still needs owner acceptance. | Identify which demo endpoints and agent operations the proposed lab needs and which requests should be denied. | Approved lab isolation rules. With those recorded, the remaining dependency for `REC-SEC-002` clears. [Exposure task](tasks/m0.md#rec-sec-001) |
| Resolve `REC-BASE-003` / DEC-07 with the relevant owners. Confirm synthetic-only or retained scope, compatibility obligations, rollback ownership, and retention. | Supply known client routes, tool assumptions, versions, and fixture/evidence needs. Record unknown deployments or consumers explicitly. | Compatibility and recovery decision. Its closure clears the remaining prerequisite for the PostgreSQL migration rehearsal `REC-DATA-003`. [DEC-07 task](tasks/m0.md#rec-base-003) |
| Obtain authenticated BUS-SOT-PIM-2026 or an attributable disposition of the missing obligations in `REC-BASE-012`. Use that for the scope decision in `REC-BASE-002`. | Bring a brief description of the demonstrated read-only journey, candidate future changes, and which changes would need new PIM behavior. | A scoped recovery decision from which the field authority, version, holds, delivery, runtime, and evaluation decisions can proceed. [Business baseline and scope](tasks/m0.md#rec-base-012) · [Scope decision](tasks/m0.md#rec-base-002) |

Keep the read-only demo version explicit. The PIM lookup exists on `feat/pim-read-only-sku` at `4f807ec`, with the route gated by `pim.agent.read-enabled`. The local `SRS.md` v0.1 mentions that branch and agent commit `6d69490` as demo references. The lookup is absent from the recovery checkout used for this handoff. The demo can supply examples and consumer assumptions. Integration into recovery belongs to the selected scope and compatibility decisions. [Activation inventory](tasks/m0.md#rec-base-010) · [Branch and endpoint evidence](../pim-agent-integration-readiness.md#runtime-endpoint-inventory)

## Tonight's agent restructuring discussion

The PIM lead will present the proposed changes. This guide leaves the design open for the discussion. For each idea, ask the AI integration lead to return:

- **Purpose and example.** What user problem does the idea solve? Show an example request and expected result, plus the current behavior where known.
- **Agent-side change.** Which adapter, tool, orchestration, response handler, or test would change? What failure modes or compatibility concerns come with it?
- **PIM dependency.** Which API or data field would it use? Does it need new permissions, a new write operation, or a change to release visibility, IDs, or version semantics?
- **Evidence.** Which fixture and negative case would show it works? Which checks can run against the pinned demo or synthetic fixtures, and which need the selected runtime?
- **Scope recommendation.** Is it necessary for an existing recovery task, or a post-recovery proposal? Name the affected task or decision, and state what you need the PIM lead to decide.

A useful opening is, “I’ll walk you through the agent changes I’m considering. Please come back with your preferred approach, what you would do entirely on the agent side, and anything that would change the PIM contract. While we are in recovery, let’s use the demo and fixtures to surface assumptions. We’ll decide the runtime and steward interface through DEC-06 and keep new feature implementation for after recovery acceptance.” [DEC-06 task](tasks/m0.md#rec-base-008)

## Decisions and sequence to watch

| Decision | Preparation lead and team input |
| --- | --- |
| **DEC-01** recovery scope and historical obligations | PIM leads charter and scope reconciliation. AI integration contributes the current demo and proposed acceptance scenario. Requires the owner's disposition of the missing baseline where applicable. [REC-BASE-002](tasks/m0.md#rec-base-002) |
| **DEC-02** field authority and intake | PIM defines the protected-field, schema and source boundaries with owners. AI integration lists proposed tool inputs, evidence needs and expected denials. [REC-BASE-004](tasks/m0.md#rec-base-004) |
| **DEC-03** family, SKU and release versions | PIM proposes write and release semantics using the race evidence. AI integration checks which tokens the client can reliably pass and how it handles conflicts. [REC-BASE-005](tasks/m0.md#rec-base-005) |
| **DEC-04** policy, holds and clearance | PIM proposes behavior with the relevant owners. AI integration tests withhold, unavailable and stale outcomes at the consumer boundary. [REC-BASE-006](tasks/m0.md#rec-base-006) |
| **DEC-05** delivery, deployment and first consumer | PIM prepares event, acknowledgement and recovery options with the consumer owner. AI integration flags whether a tool or demo actually depends on any derived view. [REC-BASE-007](tasks/m0.md#rec-base-007) |
| **DEC-06** runtime, steward interface and extensions | AI integration prepares options and fixture/live-runtime trade-offs. PIM lead decides team scope with the required owners. [REC-BASE-008](tasks/m0.md#rec-base-008) |
| **DEC-07** compatibility, data and rollback | PIM leads the owner decision. AI integration identifies dependent client versions and retention needs for agent-side evidence. [REC-BASE-003](tasks/m0.md#rec-base-003) |
| **DEC-08** thesis evaluation | AI integration prepares the comparison cases, conditions, and measures. PIM lead and supervisor or researcher confirm the protocol and thresholds. [REC-BASE-009](tasks/m0.md#rec-base-009) |

Two dependencies matter for workload planning:

- **Catalog write safety:** `REC-DATA-005` already has race evidence from `REC-DATA-004`. It still needs the approved version semantics from `REC-BASE-005` and migration/restore groundwork from `REC-DATA-003`. Changes here affect proposal conflicts, holds and later authoring. [Write safety task](tasks/m2.md#rec-data-005)
- **External agent connection:** `REC-AI-004` needs the runtime decision, scoped API behavior, and real delivery and recovery evidence from `REC-BASE-008`, `REC-API-002`, and `REC-TEST-003`. Prepare consumer fixtures and evaluation cases without treating demo success as completion of that task. [Agent integration task](tasks/m5.md#rec-ai-004)

For each work session, select one eligible task or tightly related package per person. At review, compare the changed contract and the observed results against the task's acceptance evidence. If a new discovery affects scope or dependencies, raise it against the existing task ID with the PIM lead. [Parallel work](remediation-tracker.md#12-parallel-execution-opportunities) · [Milestone gates](remediation-tracker.md#13-milestone-acceptance-gates)

## How to follow dependencies

Start with the [master dependency graph](remediation-tracker.md#10-dependency-graph) to see how work connects across milestones. For a specific task, click its **status** in the inventory below to open its live tracker row. The row's **Dependencies** column lists all direct prerequisites. Follow those links until you can identify which prerequisite or owner decision, if any, is still open. Click the **task ID** to read its scope, decision authority, acceptance evidence, and implementation record. [Master task index](remediation-tracker.md#8-master-task-index) · [Decision backlog](remediation-tracker.md#19-architectural-decision-backlog)

For example, both arrows must clear before **REC-SEC-002** can start implementation. The inventory work in **REC-BASE-010** is done, so the outstanding dependency is **REC-SEC-001**, which needs owner approval of the exposure boundary. A `READY` decision task can be ready for the owner discussion while implementation still depends on the outcome. [REC-SEC-002 tracker row](remediation-tracker.md#rec-sec-002) · [REC-SEC-001 decision task](tasks/m0.md#rec-sec-001)

```mermaid
flowchart LR
    Inventory["REC-BASE-010 · Activation inventory"] --> Isolation["REC-SEC-002 · Recovery profile"]
    Exposure["REC-SEC-001 · Exposure decision"] --> Isolation
```

### Brief an AI on one task at a time

Give the AI the selected task section, its live tracker row, and the relevant prerequisite evidence or decision links. Include nearby implementation and tests as needed. Use this handoff to choose and coordinate the task, then narrow the assignment to that task's deliverable.

> Work on **[task ID]** only. Use **[task specification link]** and **[master tracker row link]**. Before implementing, report the hard prerequisites, the evidence that each is satisfied, and any owner decision this task still needs. If a prerequisite or decision is open, stop at the blocker and tell me exactly what is missing. For a decision task, prepare the evidence and options for the responsible owner. If implementation is eligible, stay within the approved scope and run the task's acceptance checks. Return the changes, observed results, and remaining limitations. Keep the master tracker read-only.

## Full task inventory

Every **task ID** links to its detailed specification. Every **status** shows the 14 Dec snapshot and links to that task's live master row, where you can check priority and dependencies before starting. **Joint review** means both people review the boundary or acceptance evidence. M6 leads are provisional if the capability is selected.

### M0 — Rebaseline and owner decisions

Establish scope, compatibility, exposure and evaluation decisions and retain the evidence behind them.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-BASE-001](tasks/m0.md#rec-base-001) | Pin and compare the recovery baseline | PIM | [DONE](remediation-tracker.md#rec-base-001) |
| [REC-BASE-002](tasks/m0.md#rec-base-002) | Approve the recovery scope and historical obligations | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-base-002) |
| [REC-BASE-003](tasks/m0.md#rec-base-003) | Agree compatibility, data handling and rollback ownership | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-base-003) |
| [REC-BASE-004](tasks/m0.md#rec-base-004) | Pin domain ownership, field authority and intake boundary | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-base-004) |
| [REC-BASE-005](tasks/m0.md#rec-base-005) | Decide family, SKU and release version semantics | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-base-005) |
| [REC-BASE-006](tasks/m0.md#rec-base-006) | Decide scoped holds, eligibility and recall ordering | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-base-006) |
| [REC-BASE-007](tasks/m0.md#rec-base-007) | Choose consumer, delivery guarantees and deployment shape | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-base-007) |
| [REC-BASE-008](tasks/m0.md#rec-base-008) | Choose agent runtime, steward interface and extension scope | AI integration · joint review | [BLOCKED](remediation-tracker.md#rec-base-008) |
| [REC-BASE-009](tasks/m0.md#rec-base-009) | Approve thesis evaluation protocol and acceptance thresholds | AI integration · joint review | [BLOCKED](remediation-tracker.md#rec-base-009) |
| [REC-SEC-001](tasks/m0.md#rec-sec-001) | Record and contain unsafe exposure during recovery | PIM · joint review | [READY](remediation-tracker.md#rec-sec-001) |
| [REC-BASE-010](tasks/m0.md#rec-base-010) | Trace enabled commands, workers and contract users | PIM · joint review | [DONE](remediation-tracker.md#rec-base-010) |
| [REC-BASE-012](tasks/m0.md#rec-base-012) | Recover the business baseline referenced by the project charter | PIM | [BLOCKED](remediation-tracker.md#rec-base-012) |

### M1 — Runtime and persistence

Verify the lab and CI, rehearse schema upgrades and rollback, and enforce the safe recovery profile.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-OPS-001](tasks/m1.md#rec-ops-001) | Make the isolated runtime and build reproducible | PIM | [DONE](remediation-tracker.md#rec-ops-001) |
| [REC-TEST-001](tasks/m1.md#rec-test-001) | Require a real PostgreSQL CI verification lane | PIM | [DONE](remediation-tracker.md#rec-test-001) |
| [REC-DATA-001](tasks/m1.md#rec-data-001) | Restore saved Catalog families and variants without replaying commands | PIM | [DONE](remediation-tracker.md#rec-data-001) |
| [REC-DATA-002](tasks/m1.md#rec-data-002) | Round-trip typed attributes, legacy masks and child metadata | PIM | [DONE](remediation-tracker.md#rec-data-002) |
| [REC-DATA-003](tasks/m1.md#rec-data-003) | Establish additive schema upgrades and rollback rehearsal | PIM | [BLOCKED](remediation-tracker.md#rec-data-003) |
| [REC-SEC-002](tasks/m1.md#rec-sec-002) | Enforce internal-only or disabled recovery profile | PIM · joint review | [NOT_STARTED](remediation-tracker.md#rec-sec-002) |

### M2 — Domain and access

Establish safe writes, clear context boundaries, attributable authority, and durable holds and eligibility.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-DATA-004](tasks/m2.md#rec-data-004) | Measure Catalog write races and graph cost | PIM | [DONE](remediation-tracker.md#rec-data-004) |
| [REC-DATA-005](tasks/m2.md#rec-data-005) | Prevent lost aggregate updates and surface commit conflicts | PIM | [BLOCKED](remediation-tracker.md#rec-data-005) |
| [REC-DOM-001](tasks/m2.md#rec-dom-001) | Guard family and SKU authoring and activation transitions | PIM | [BLOCKED](remediation-tracker.md#rec-dom-001) |
| [REC-SEC-003](tasks/m2.md#rec-sec-003) | Authenticate human and machine actors | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-sec-003) |
| [REC-SEC-004](tasks/m2.md#rec-sec-004) | Enforce command permissions and attributable decisions | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-sec-004) |
| [REC-ARCH-001](tasks/m2.md#rec-arch-001) | Replace private Catalog and Taxonomy reads with published ports | PIM | [BLOCKED](remediation-tracker.md#rec-arch-001) |
| [REC-ARCH-002](tasks/m2.md#rec-arch-002) | Enforce real module and schema ownership in CI | PIM | [NOT_STARTED](remediation-tracker.md#rec-arch-002) |
| [REC-HOLD-001](tasks/m2.md#rec-hold-001) | Persist hold reasons through placement and restoration | PIM | [BLOCKED](remediation-tracker.md#rec-hold-001) |
| [REC-HOLD-002](tasks/m2.md#rec-hold-002) | Identify scoped holds and authorize exact clearance | PIM | [BLOCKED](remediation-tracker.md#rec-hold-002) |
| [REC-POL-001](tasks/m2.md#rec-pol-001) | Evaluate one authoritative scoped policy for revisions and release | PIM | [BLOCKED](remediation-tracker.md#rec-pol-001) |
| [REC-POL-002](tasks/m2.md#rec-pol-002) | Invalidate stale clearance and recheck holds at release | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-pol-002) |
| [REC-TAX-002](tasks/m2.md#rec-tax-002) | Maintain or deliberately restrict category hierarchy mutations | PIM | [BLOCKED](remediation-tracker.md#rec-tax-002) |
| [REC-FIN-001](tasks/m2.md#rec-fin-001) | Align active product-owned logistics and commercial attributes | PIM | [BLOCKED](remediation-tracker.md#rec-fin-001) |

### M3 — Governed workflow and PIM contracts

Prove one supplier-to-release journey. The agent relies on the version, evidence and error behavior established here.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-TAX-001](tasks/m3.md#rec-tax-001) | Publish immutable category schemas and validate typed values | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-tax-001) |
| [REC-INT-001](tasks/m3.md#rec-int-001) | Stage raw supplier evidence and quarantine invalid records | PIM | [BLOCKED](remediation-tracker.md#rec-int-001) |
| [REC-INT-002](tasks/m3.md#rec-int-002) | Promote validated staged facts to a governed Catalog draft | PIM | [BLOCKED](remediation-tracker.md#rec-int-002) |
| [REC-AI-001](tasks/m3.md#rec-ai-001) | Persist typed revision-bound proposals and evidence | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-ai-001) |
| [REC-AI-002](tasks/m3.md#rec-ai-002) | Enforce protected-field precedence and attributable review | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-ai-002) |
| [REC-AI-003](tasks/m3.md#rec-ai-003) | Make stale or repeated promotion conflict atomically | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-ai-003) |
| [REC-DOM-002](tasks/m3.md#rec-dom-002) | Persist immutable releases and exact family/SKU history | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-dom-002) |
| [REC-EVT-001](tasks/m3.md#rec-evt-001) | Specify public event facts, identity and ordering | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-evt-001) |
| [REC-EVT-002](tasks/m3.md#rec-evt-002) | Commit release, restriction and covered event rows atomically | PIM | [BLOCKED](remediation-tracker.md#rec-evt-002) |
| [REC-API-001](tasks/m3.md#rec-api-001) | Reconcile enabled HTTP contracts and domain error responses | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-api-001) |
| [REC-API-002](tasks/m3.md#rec-api-002) | Expose scoped product, proposal and historical release discovery | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-api-002) |
| [REC-TEST-002](tasks/m3.md#rec-test-002) | Prove supplier-to-release through the governed API | PIM · joint review | [NOT_STARTED](remediation-tracker.md#rec-test-002) |

### M4 — Delivery and recovery

Prove one approved subscriber with durable receipts, restriction handling, and replay and restore evidence.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-EVT-003](tasks/m4.md#rec-evt-003) | Deliver outbox rows through one acknowledged recovery path | PIM | [BLOCKED](remediation-tracker.md#rec-evt-003) |
| [REC-EVT-004](tasks/m4.md#rec-evt-004) | Provision message routing and independent subscription identities | PIM | [BLOCKED](remediation-tracker.md#rec-evt-004) |
| [REC-EVT-005](tasks/m4.md#rec-evt-005) | Commit consumer receipt and effect together | PIM | [BLOCKED](remediation-tracker.md#rec-evt-005) |
| [REC-READ-001](tasks/m4.md#rec-read-001) | Persist one downstream projection or Bronze receipt with a cursor | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-read-001) |
| [REC-READ-002](tasks/m4.md#rec-read-002) | Rebuild downstream state and reconcile from a watermark | PIM | [NOT_STARTED](remediation-tracker.md#rec-read-002) |
| [REC-SAFE-001](tasks/m4.md#rec-safe-001) | Prevent stale or unknown downstream eligibility from becoming available | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-safe-001) |
| [REC-OPS-002](tasks/m4.md#rec-ops-002) | Expose readiness, lag, failed messages and bounded dependency behavior | PIM | [NOT_STARTED](remediation-tracker.md#rec-ops-002) |
| [REC-OPS-003](tasks/m4.md#rec-ops-003) | Rehearse deployment, backup restore and read-side recovery | PIM | [NOT_STARTED](remediation-tracker.md#rec-ops-003) |
| [REC-TEST-003](tasks/m4.md#rec-test-003) | Prove full delivery and recovery against PostgreSQL and Kafka | PIM · joint review | [NOT_STARTED](remediation-tracker.md#rec-test-003) |

### M5 — Acceptance and evaluation

Prove the selected interface and experience, review compatibility and safe exposure, then decide when feature work can resume.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-UI-001](tasks/m5.md#rec-ui-001) | Demonstrate one steward journey using the approved interface | AI integration · joint review | [BLOCKED](remediation-tracker.md#rec-ui-001) |
| [REC-AI-004](tasks/m5.md#rec-ai-004) | Connect the approved external agent runtime when selected | AI integration · joint review | [BLOCKED](remediation-tracker.md#rec-ai-004) |
| [REC-TEST-004](tasks/m5.md#rec-test-004) | Measure accepted lab workload and resource envelope | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-test-004) |
| [REC-RES-001](tasks/m5.md#rec-res-001) | Evaluate agent understanding and recovery with matched safeguards | AI integration · joint review | [BLOCKED](remediation-tracker.md#rec-res-001) |
| [REC-RES-002](tasks/m5.md#rec-res-002) | Compare human-only and AI-assisted steward outcomes | AI integration · joint review | [BLOCKED](remediation-tracker.md#rec-res-002) |
| [REC-DATA-006](tasks/m5.md#rec-data-006) | Cut over working data, contracts and retained release history safely | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-data-006) |
| [REC-MAINT-001](tasks/m5.md#rec-maint-001) | Retire superseded relay, state and adapter paths after cutover | PIM | [NOT_STARTED](remediation-tracker.md#rec-maint-001) |
| [REC-MAINT-002](tasks/m5.md#rec-maint-002) | Align onboarding and historical progress references with verified behavior | PIM · joint review | [NOT_STARTED](remediation-tracker.md#rec-maint-002) |
| [REC-SEC-005](tasks/m5.md#rec-sec-005) | Verify safe exposure of the approved recovery slice | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-sec-005) |
| [REC-BASE-011](tasks/m5.md#rec-base-011) | Accept resumption of normal feature development | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-base-011) |

### M6 — Deferred capabilities

Keep these visible for scope review. Each selected capability requires explicit approval and its own release evidence.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-SAFE-002](tasks/m6.md#rec-safe-002) | Deliver retained recall QoS and external PONR interoperability | PIM | [DEFERRED](remediation-tracker.md#rec-safe-002) |
| [REC-BND-001](tasks/m6.md#rec-bnd-001) | Repair bundle cascade SQL and bound parent updates | PIM | [DEFERRED](remediation-tracker.md#rec-bnd-001) |
| [REC-SAFE-003](tasks/m6.md#rec-safe-003) | Enforce authoritative bundle masking and optional cache hydration | PIM | [DEFERRED](remediation-tracker.md#rec-safe-003) |
| [REC-CHAN-001](tasks/m6.md#rec-chan-001) | Bind marketplace feedback to exact submitted release and channel | PIM | [DEFERRED](remediation-tracker.md#rec-chan-001) |
| [REC-CHAN-002](tasks/m6.md#rec-chan-002) | Integrate external price and stock into durable readiness | PIM | [DEFERRED](remediation-tracker.md#rec-chan-002) |
| [REC-CHAN-003](tasks/m6.md#rec-chan-003) | Make embargo, outbound delivery and cache invalidation durable | PIM | [DEFERRED](remediation-tracker.md#rec-chan-003) |
| [REC-DAM-001](tasks/m6.md#rec-dam-001) | Restore asset identity and license state across storage and scans | PIM | [DEFERRED](remediation-tracker.md#rec-dam-001) |
| [REC-DAM-002](tasks/m6.md#rec-dam-002) | Carry stable licensed asset IDs into Catalog release and expiry | PIM | [DEFERRED](remediation-tracker.md#rec-dam-002) |
| [REC-DAM-003](tasks/m6.md#rec-dam-003) | Align binary storage and truthful rendition processing | PIM | [DEFERRED](remediation-tracker.md#rec-dam-003) |
| [REC-LOC-001](tasks/m6.md#rec-loc-001) | Restore regional items and release one locale override reliably | PIM | [DEFERRED](remediation-tracker.md#rec-loc-001) |
| [REC-FIN-002](tasks/m6.md#rec-fin-002) | Verify temporal financial and logistics history under concurrency | PIM | [DEFERRED](remediation-tracker.md#rec-fin-002) |
| [REC-REL-001](tasks/m6.md#rec-rel-001) | Define and add approved merchandising relationships | PIM | [DEFERRED](remediation-tracker.md#rec-rel-001) |
| [REC-ANL-001](tasks/m6.md#rec-anl-001) | Add independent Bronze ingestion for an approved additional analytics consumer | PIM | [DEFERRED](remediation-tracker.md#rec-anl-001) |
| [REC-ANL-002](tasks/m6.md#rec-anl-002) | Assess larger analytics, search and deployment only against measured needs | PIM | [DEFERRED](remediation-tracker.md#rec-anl-002) |
| [REC-INT-003](tasks/m6.md#rec-int-003) | Version and review reusable supplier mappings if retained | PIM | [DEFERRED](remediation-tracker.md#rec-int-003) |
| [REC-ANL-003](tasks/m6.md#rec-anl-003) | Validate forecasting and decision support if retained | PIM | [DEFERRED](remediation-tracker.md#rec-anl-003) |
