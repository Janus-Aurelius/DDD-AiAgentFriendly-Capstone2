# PIM and AI integration recovery handoff

Prepared 14 December 2026 for the two-person project team. The inventory reflects the master tracker on that date, with `phase1_DDD_PIM` at `9b2a904` as the repository reference.

## What we are agreeing to

**Recovery comes first.** The [owner-approved synthetic analytics assessment](pim-medallion-agent-pilot.md) can run in parallel with recovery. Finish the approved remediation scope and reach the `REC-BASE-011` decision before resuming normal feature development. All 78 tracker tasks appear in the inventory below, including completed work and the M6 tasks. Deferred work becomes a recovery obligation only after an explicit scope decision and the applicable gates. Record ideas, impacts and questions while keeping implementation within approved remediation. [Resumption gate](remediation-tracker.md#rec-base-011) · [Deferred scope](remediation-tracker.md#20-deferred-and-future-development-backlog)

The **PIM lead** owns the PIM workstream and has the final say on team scope, product behavior, shared contracts, consequential design choices, and acceptance. The **AI integration lead** owns the agent workstream and leads the technical investigation and proposals on that side. Both can make routine implementation choices within the agreed boundary. The PIM lead records the team decision after consulting the AI integration lead and obtaining any acceptance the tracker reserves for a supervisor, data owner, consumer owner, or operator. A work lead owns execution and evidence for a task. Approval authority follows the decision record. [Decision authority and required outputs](remediation-tracker.md#19-architectural-decision-backlog)

### Which file to use

| Question | Where to go |
| --- | --- |
| What should I work on, who should I involve, and what do I hand over? | Start here. Lead assignments in the inventory are proposed working assignments based on the agreed PIM and AI integration split. |
| Can I start this task, and what is its official status? | Open its row in the [master remediation tracker](remediation-tracker.md#8-master-task-index). Use its hard prerequisites, current status, decisions, and milestone gates. Treat the master tracker as read-only during team coordination and raise corrections with the PIM lead. |
| What do I build or investigate, and how do I prove it? | Open the linked task specification. Read **Scope and objective**, **Decision authority and external inputs**, **Acceptance evidence**, and **Implementation record**. Keep execution results and evidence in that record or the linked PR. |
| What did we actually authorize? | Use the attributable decision or approved requirement referenced by the task. Capture the chosen option, rejected alternatives, rationale, scope, approver, and verification. A discussion note can carry an open proposal. |

## How we divide the work

The PIM lead is also the overall project lead. The AI integration teammate retains ownership of the agent runtime, planning, context management and semantic consumption. The project lead is temporarily implementing part of the AI semantic work under SEM-001. The teammate reviews and accepts the runtime and consumer handoff. Source owners validate domain and analytical metadata, and both leads verify shared contracts. [Cross-workstream ownership and sequence](semantic-convergence-reconciliation.md)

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

The live tracker now records **60 DONE**, **1 READY**, **0 IN_PROGRESS**, **5 BLOCKED**, **1 NOT_STARTED**, **12 DEFERRED**. The inventory includes historical status rows and dated updates. Check the live tracker before starting a task.

| PIM lead | AI integration lead | Result you can review together |
| --- | --- | --- |
| Apply the approved DEC-02 field authority and staging decisions under REC-BASE-004. | Pin the schema/proposal fixture and confirm visibility, version and denial behavior. | Local intake and protected-field implementation remains gated by schema and permission work. [DEC-02](tasks/m0.md#rec-base-004) |
| Maintain verified PIM isolation and continue with authentication and module boundaries. | Defer the current REST repair. Capture semantic interface requirements for a later joint decision using synthetic fixtures. | PIM isolation accepted. Live agent access stays gated. [REC-SEC-002](tasks/m1.md#rec-sec-002) |
| Apply approved DEC-05 delivery and DEC-06 agent runtime decisions in their gated work. | Identify the approved demo tool requirements and projection dependencies. | An approved delivery path and gated agent runtime. [REC-BASE-007](tasks/m0.md#rec-base-007) · [REC-BASE-008](tasks/m0.md#rec-base-008) |

Keep the read-only demo version explicit. The published-SKU controller is in the current PIM checkout, and packaged recovery keeps that route absent even with its historical flag enabled. The Spring AI fixture at ac0894c maps an absent route to NOT_FOUND, and that adapter issue is deferred. The PIM isolation decision is complete. [REC-SEC-002 evidence](tasks/m1.md#rec-sec-002)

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
| **DEC-02** field authority and intake | DEC-02 is approved. PIM owns the protected-field, schema and source boundaries; AI integration reviews proposed tool inputs, evidence needs and denials in the downstream tasks. [REC-BASE-004](tasks/m0.md#rec-base-004) |
| **DEC-03** family, SKU and release versions | PIM proposes write and release semantics using the race evidence. AI integration checks which tokens the client can reliably pass and how it handles conflicts. [REC-BASE-005](tasks/m0.md#rec-base-005) |
| **DEC-04** policy, holds and clearance | DEC-04 approved. PIM implements exact scoped holds and committed restriction facts once downstream prerequisites clear. AI integration owns pinned withheld, unavailable and stale-outcome checks. External express recall and PONR remain deferred. [REC-BASE-006](tasks/m0.md#rec-base-006) |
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

Every **task ID** links to its detailed specification. Status links show the 14 Dec snapshot unless a dated update is noted, and lead to each task’s live master row, where you can check priority and dependencies before starting. **Joint review** means both people review the boundary or acceptance evidence. M6 leads are provisional if the capability is selected.

### M0 — Rebaseline and owner decisions

Establish scope, compatibility, exposure and evaluation decisions and retain the evidence behind them.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-BASE-001](tasks/m0.md#rec-base-001) | Pin and compare the recovery baseline | PIM | [DONE](remediation-tracker.md#rec-base-001) |
| [REC-BASE-002](tasks/m0.md#rec-base-002) | Approve the recovery scope and historical obligations | PIM · joint review | [DONE](remediation-tracker.md#rec-base-002) · 26 Dec |
| [REC-BASE-003](tasks/m0.md#rec-base-003) | Agree compatibility, data handling and rollback ownership | PIM · joint review | [DONE](remediation-tracker.md#rec-base-003) · 26 Dec |
| [REC-BASE-004](tasks/m0.md#rec-base-004) | Pin domain ownership, field authority and intake boundary | PIM · joint review | [DONE](remediation-tracker.md#rec-base-004) · 26 Dec |
| [REC-BASE-005](tasks/m0.md#rec-base-005) | Decide family, SKU and release version semantics | PIM · joint review | [DONE](remediation-tracker.md#rec-base-005) · 26 Dec |
| [REC-BASE-006](tasks/m0.md#rec-base-006) | Decide scoped holds, eligibility and recall ordering | PIM · joint review | [DONE](remediation-tracker.md#rec-base-006) · 26 Dec |
| [REC-BASE-007](tasks/m0.md#rec-base-007) | Choose consumer, delivery guarantees and deployment shape | PIM · joint review | [DONE](remediation-tracker.md#rec-base-007) · 26 Dec |
| [REC-BASE-008](tasks/m0.md#rec-base-008) | Choose agent runtime, steward interface and extension scope | AI integration · joint review | [DONE](remediation-tracker.md#rec-base-008) · 26 Dec |
| [REC-BASE-009](tasks/m0.md#rec-base-009) | Approve thesis evaluation protocol and acceptance thresholds | AI integration · joint review | [DONE](remediation-tracker.md#rec-base-009) · 27 Dec |
| [REC-SEC-001](tasks/m0.md#rec-sec-001) | Record and contain unsafe exposure during recovery | PIM · joint review | [DONE](remediation-tracker.md#rec-sec-001) · 26 Dec |
| [REC-BASE-010](tasks/m0.md#rec-base-010) | Trace enabled commands, workers and contract users | PIM · joint review | [DONE](remediation-tracker.md#rec-base-010) |
| [REC-BASE-012](tasks/m0.md#rec-base-012) | Recover the business baseline referenced by the project charter | PIM | [DONE](remediation-tracker.md#rec-base-012) · 26 Dec |

### M1 — Runtime and persistence

Verify the lab and CI, rehearse schema upgrades and rollback, and enforce the safe recovery profile.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-OPS-001](tasks/m1.md#rec-ops-001) | Make the isolated runtime and build reproducible | PIM | [DONE](remediation-tracker.md#rec-ops-001) |
| [REC-TEST-001](tasks/m1.md#rec-test-001) | Require a real PostgreSQL CI verification lane | PIM | [DONE](remediation-tracker.md#rec-test-001) |
| [REC-DATA-001](tasks/m1.md#rec-data-001) | Restore saved Catalog families and variants without replaying commands | PIM | [DONE](remediation-tracker.md#rec-data-001) |
| [REC-DATA-002](tasks/m1.md#rec-data-002) | Round-trip typed attributes, legacy masks and child metadata | PIM | [DONE](remediation-tracker.md#rec-data-002) |
| [REC-DATA-003](tasks/m1.md#rec-data-003) | Verify fresh PostgreSQL boot for the disposable lab | PIM | [DONE](remediation-tracker.md#rec-data-003) · 26 Dec |
| [REC-SEC-002](tasks/m1.md#rec-sec-002) | Enforce internal-only or disabled recovery profile | PIM · joint review | [DONE](remediation-tracker.md#rec-sec-002) · 26 Dec |

### M2 — Domain and access

Establish safe writes, clear context boundaries, attributable authority, and durable holds and eligibility.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-DATA-004](tasks/m2.md#rec-data-004) | Measure Catalog write races and graph cost | PIM | [DONE](remediation-tracker.md#rec-data-004) |
| [REC-DATA-005](tasks/m2.md#rec-data-005) | Prevent lost aggregate updates and surface commit conflicts | PIM | [DONE](remediation-tracker.md#rec-data-005) · 26 Dec |
| [REC-DOM-001](tasks/m2.md#rec-dom-001) | Guard family and SKU authoring and activation transitions | PIM | [DONE](remediation-tracker.md#rec-dom-001) · 26 Dec |
| [REC-SEC-003](tasks/m2.md#rec-sec-003) | Authenticate human and machine actors | PIM · joint review | [DONE](remediation-tracker.md#rec-sec-003) · 27 Dec |
| [REC-SEC-004](tasks/m2.md#rec-sec-004) | Enforce command permissions and attributable decisions | PIM · joint review | [DONE](remediation-tracker.md#rec-sec-004) · PIM lab · 28 Dec |
| [REC-ARCH-001](tasks/m2.md#rec-arch-001) | Replace private Catalog and Taxonomy reads with published ports | PIM | [DONE](remediation-tracker.md#rec-arch-001) · 27 Dec |
| [REC-ARCH-002](tasks/m2.md#rec-arch-002) | Enforce real module and schema ownership in CI | PIM | [DONE](remediation-tracker.md#rec-arch-002) · 27 Dec |
| [REC-HOLD-001](tasks/m2.md#rec-hold-001) | Persist hold reasons through placement and restoration | PIM | [DONE](remediation-tracker.md#rec-hold-001) · 27 Dec |
| [REC-HOLD-002](tasks/m2.md#rec-hold-002) | Identify scoped holds and authorize exact clearance | PIM | [DONE](remediation-tracker.md#rec-hold-002) · 27 Dec |
| [REC-POL-001](tasks/m2.md#rec-pol-001) | Evaluate one authoritative scoped policy for revisions and release | PIM | [DONE](remediation-tracker.md#rec-pol-001) · 27 Dec |
| [REC-POL-002](tasks/m2.md#rec-pol-002) | Invalidate stale clearance and recheck holds at release | PIM · joint review | [DONE](remediation-tracker.md#rec-pol-002) · 28 Dec |
| [REC-TAX-002](tasks/m2.md#rec-tax-002) | Maintain or deliberately restrict category hierarchy mutations | PIM | [DONE](remediation-tracker.md#rec-tax-002) · 27 Dec |
| [REC-FIN-001](tasks/m2.md#rec-fin-001) | Align active product-owned logistics and commercial attributes | PIM | [DONE](remediation-tracker.md#rec-fin-001) · 26 Dec |

### M3 — Governed workflow and PIM contracts

Prove one supplier-to-release journey. The agent relies on the version, evidence and error behavior established here.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-TAX-001](tasks/m3.md#rec-tax-001) | Publish immutable category schemas and validate typed values | PIM · joint review | [DONE](remediation-tracker.md#rec-tax-001) · 27 Dec |
| [REC-INT-001](tasks/m3.md#rec-int-001) | Stage raw supplier evidence and quarantine invalid records | PIM | [DONE](remediation-tracker.md#rec-int-001) · PIM lab |
| [REC-INT-002](tasks/m3.md#rec-int-002) | Promote validated staged facts to a governed Catalog draft | PIM | [DONE](remediation-tracker.md#rec-int-002) · Isolated supplier lineage |
| [REC-AI-001](tasks/m3.md#rec-ai-001) | Persist typed revision-bound proposals and evidence | PIM · joint review | [DONE](remediation-tracker.md#rec-ai-001) · Loopback provider verified |
| [REC-AI-002](tasks/m3.md#rec-ai-002) | Enforce protected-field precedence and attributable review | PIM · joint review | [DONE](remediation-tracker.md#rec-ai-002) · PIM review verified |
| [REC-AI-003](tasks/m3.md#rec-ai-003) | Make stale or repeated promotion conflict atomically | PIM · joint review | [DONE](remediation-tracker.md#rec-ai-003) · PIM draft promotion |
| [REC-DOM-002](tasks/m3.md#rec-dom-002) | Persist immutable releases and exact family/SKU history | PIM · joint review | [DONE](remediation-tracker.md#rec-dom-002) · PIM lab · 28 Dec |
| [REC-EVT-001](tasks/m3.md#rec-evt-001) | Specify public event facts, identity and ordering | PIM · joint review | [DONE](remediation-tracker.md#rec-evt-001) · 27 Dec |
| [REC-EVT-002](tasks/m3.md#rec-evt-002) | Commit release, restriction and covered event rows atomically | PIM | [DONE](remediation-tracker.md#rec-evt-002) · Atomic persistence |
| [REC-API-001](tasks/m3.md#rec-api-001) | Reconcile enabled HTTP contracts and domain error responses | PIM · joint review | [DONE](remediation-tracker.md#rec-api-001) · Packaged readiness accepted |
| [REC-API-002](tasks/m3.md#rec-api-002) | Expose scoped product, proposal and historical release discovery | PIM · joint review | [DONE](remediation-tracker.md#rec-api-002) · Isolated scoped discovery |
| [REC-TEST-002](tasks/m3.md#rec-test-002) | Prove supplier-to-release through the governed API | PIM · joint review | [DONE](remediation-tracker.md#rec-test-002) · Signed synthetic governed journey |

### M4 — Delivery and recovery

Prove one approved subscriber with durable receipts, restriction handling, and replay and restore evidence.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-EVT-003](tasks/m4.md#rec-evt-003) | Deliver outbox rows through one acknowledged recovery path | PIM | [DONE](remediation-tracker.md#rec-evt-003) · Isolated Kafka relay |
| [REC-EVT-004](tasks/m4.md#rec-evt-004) | Provision message routing and independent subscription identities | PIM | [DONE](remediation-tracker.md#rec-evt-004) · 27 Dec |
| [REC-EVT-005](tasks/m4.md#rec-evt-005) | Commit consumer receipt and effect together | PIM | [DONE](remediation-tracker.md#rec-evt-005) · Transactional channel consumer |
| [REC-READ-001](tasks/m4.md#rec-read-001) | Persist one downstream projection or Bronze receipt with a cursor | PIM · joint review | [DONE](remediation-tracker.md#rec-read-001) · Internal channel projection |
| [REC-READ-002](tasks/m4.md#rec-read-002) | Rebuild downstream state and reconcile from a watermark | PIM | [DONE](remediation-tracker.md#rec-read-002) · Checkpoint rebuild verified |
| [REC-SAFE-001](tasks/m4.md#rec-safe-001) | Prevent stale or unknown downstream eligibility from becoming available | PIM · joint review | [DONE](remediation-tracker.md#rec-safe-001) · Isolated current-authority eligibility |
| [REC-OPS-002](tasks/m4.md#rec-ops-002) | Expose readiness, lag, failed messages and bounded dependency behavior | PIM | [DONE](remediation-tracker.md#rec-ops-002) |
| [REC-OPS-003](tasks/m4.md#rec-ops-003) | Rehearse deployment, backup restore and read-side recovery | PIM | [DONE](remediation-tracker.md#rec-ops-003) · Synthetic lab restore and replay |
| [REC-TEST-003](tasks/m4.md#rec-test-003) | Prove full delivery and recovery against PostgreSQL and Kafka | PIM · joint review | [DONE](remediation-tracker.md#rec-test-003) · Signed delivery and recovery |

### M5 — Acceptance and evaluation

Prove the selected interface and experience, review compatibility and safe exposure, then decide when feature work can resume.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-UI-001](tasks/m5.md#rec-ui-001) | Demonstrate one steward journey using the approved interface | AI integration · joint review | [READY](remediation-tracker.md#rec-ui-001) |
| [REC-AI-004](tasks/m5.md#rec-ai-004) | Connect the approved external agent runtime when selected | AI integration · joint review | [BLOCKED](remediation-tracker.md#rec-ai-004) · External loopback binding verified; [joint approval pending](rec-ai-004-joint-approval.md) |
| [REC-TEST-004](tasks/m5.md#rec-test-004) | Measure accepted lab workload and resource envelope | PIM · joint review | [DONE](remediation-tracker.md#rec-test-004) · DEC-08 lab results |
| [REC-RES-001](tasks/m5.md#rec-res-001) | Evaluate agent understanding and recovery with matched safeguards | AI integration · joint review | [BLOCKED](remediation-tracker.md#rec-res-001) |
| [REC-RES-002](tasks/m5.md#rec-res-002) | Compare human-only and AI-assisted steward outcomes | AI integration · joint review | [BLOCKED](remediation-tracker.md#rec-res-002) |
| [REC-DATA-006](tasks/m5.md#rec-data-006) | Cut over working data, contracts and retained release history safely | PIM · joint review | [DONE for fresh start](remediation-tracker.md#rec-data-006) · Retained cutover requires separate approval |
| [REC-MAINT-001](tasks/m5.md#rec-maint-001) | Retire superseded relay, state and adapter paths after cutover | PIM | [IN_PROGRESS](remediation-tracker.md#rec-maint-001) · Catalog launcher retired, parser review awaits deployed caller confirmation |
| [REC-MAINT-002](tasks/m5.md#rec-maint-002) | Align onboarding and historical progress references with verified behavior | PIM · joint review | [DONE](remediation-tracker.md#rec-maint-002) · Verified onboarding and historical pointers |
| [REC-SEC-005](tasks/m5.md#rec-sec-005) | Verify safe exposure of the approved recovery slice | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-sec-005) |
| [REC-BASE-011](tasks/m5.md#rec-base-011) | Accept resumption of normal feature development | PIM · joint review | [BLOCKED](remediation-tracker.md#rec-base-011) |

### M6 — Deferred capabilities

Keep these visible for scope review. Each selected capability requires explicit approval and its own release evidence.

| Task | Work | Proposed lead | 14 Dec snapshot |
| --- | --- | --- | --- |
| [REC-SAFE-002](tasks/m6.md#rec-safe-002) | Deliver retained recall QoS and external PONR interoperability | PIM | [DONE](remediation-tracker.md#rec-safe-002) · Synthetic digital withdrawal only. Live recall and physical handoff remain gated. |
| [REC-BND-001](tasks/m6.md#rec-bnd-001) | Repair bundle cascade SQL and bound parent updates | PIM | [DONE](remediation-tracker.md#rec-bnd-001) · PostgreSQL synthetic cascade only |
| [REC-SAFE-003](tasks/m6.md#rec-safe-003) | Enforce authoritative bundle masking and optional cache hydration | PIM | [DONE](remediation-tracker.md#rec-safe-003) · Verified PostgreSQL synthetic bundle eligibility |
| [REC-CHAN-001](tasks/m6.md#rec-chan-001) | Bind marketplace feedback to exact submitted release and channel | PIM | [DONE](remediation-tracker.md#rec-chan-001) · Synthetic attempt ledger and feedback only. Live sender and semantic/analytics exposure require separate review. |
| [REC-CHAN-002](tasks/m6.md#rec-chan-002) | Integrate external price and stock into durable readiness | PIM | [DONE](remediation-tracker.md#rec-chan-002) · Synthetic versioned commerce and readiness only |
| [REC-CHAN-003](tasks/m6.md#rec-chan-003) | Make embargo, outbound delivery and cache invalidation durable | PIM | [DONE](remediation-tracker.md#rec-chan-003) · Synthetic PostgreSQL scheduling, dispatch and reconciliation only |
| [REC-DAM-001](tasks/m6.md#rec-dam-001) | Restore asset identity and license state across storage and scans | PIM | [DONE](remediation-tracker.md#rec-dam-001) · Synthetic CAMPAIGN_MARKETING rights foundation |
| [REC-DAM-002](tasks/m6.md#rec-dam-002) | Carry stable licensed asset IDs into Catalog release and expiry | PIM | [DONE](remediation-tracker.md#rec-dam-002) · Synthetic Orchard release asset references and suitability |
| [REC-DAM-003](tasks/m6.md#rec-dam-003) | Align binary storage and truthful rendition processing | PIM | [DONE](remediation-tracker.md#rec-dam-003) · Private synthetic PNG and thumbnail journey verified. [Scoped bindings](dam-campaign-demonstration.md#scoped-semantic-and-graphql-consumer-proposal) await source-owner and AI integration review. |
| [REC-LOC-001](tasks/m6.md#rec-loc-001) | Restore regional items and release one locale override reliably | PIM | [DONE](remediation-tracker.md#rec-loc-001) · Synthetic vi-VN representation and durable consumer only |
| [REC-FIN-002](tasks/m6.md#rec-fin-002) | Verify temporal financial and logistics history under concurrency | PIM | [DONE](remediation-tracker.md#rec-fin-002) · Fresh-schema PostgreSQL acceptance |
| [REC-REL-001](tasks/m6.md#rec-rel-001) | Define and add approved merchandising relationships | PIM | [DONE](remediation-tracker.md#rec-rel-001) · Synthetic Accessory and curated Alternative. Semantic and consumer publication require separate review. |
| [REC-ANL-001](tasks/m6.md#rec-anl-001) | Add independent Bronze ingestion for an approved additional analytics consumer | PIM | [DONE](remediation-tracker.md#rec-anl-001) · Isolated Bronze delivery and replay |
| [REC-ANL-002](tasks/m6.md#rec-anl-002) | Assess larger analytics, search and deployment only against measured needs | PIM | [DONE](remediation-tracker.md#rec-anl-002) · [Verified relational assessment](pim-medallion-agent-pilot.md) |
| [REC-INT-003](tasks/m6.md#rec-int-003) | Version and review reusable supplier mappings if retained | PIM | [DONE](remediation-tracker.md#rec-int-003) · Three registered fictional suppliers in the isolated lab. Future semantic publication requires source-owner and AI integration review. |
| [REC-ANL-003](tasks/m6.md#rec-anl-003) | Validate forecasting and decision support if retained | PIM | [DONE](remediation-tracker.md#rec-anl-003) |
| [REC-ANL-004](tasks/m6.md#rec-anl-004) | Integrate versioned forecasting through Bronze-to-Gold | PIM · analytics | [DONE](remediation-tracker.md#rec-anl-004) · Bounded Gold, replay and batching verified |
