# PIM, Medallion, and agent convergence

The owner approved two parallel tracks and a bounded synthetic pilot under [REC-ANL-002](tasks/m6.md#rec-anl-002). Catalog, Taxonomy and Compliance remain the authorities for product data, schema, release and restrictions. The Medallion owns analytical datasets and results. The agent interprets intent, invokes authorized operations and explains evidence. PIM startup and business commands have no dependency on either system.

```mermaid
flowchart LR
    Agent["One agent runtime"] -->|Operational grants| PIM["PIM authority"]
    Agent -->|Analytical grants| Gold["Gold metrics and scenario service"]
    PIM -->|Committed v1 facts| Bronze["Independent Bronze consumer"]
    Commercial["Synthetic commercial inputs"] --> Bronze
    Bronze --> Silver["Point-in-time Silver"]
    Silver --> Gold
    Gold -->|Current eligibility for actionable plans| PIM
```

## Decision reconciliation

| Decision | Pilot interpretation |
| --- | --- |
| DEC-01 / DEC-04 | Reuse the selected Vietnam online scope and independent holds. Historical analytics records past eligibility. Current PIM authority determines whether a proposed plan is actionable. |
| DEC-05 | Keep the existing relay and operational projection. The approved pilot direction adds one independently permissioned Bronze group as a lab extension. Provisioning, sink ownership, replay and evidence remain REC-ANL-001 acceptance work. |
| DEC-06 / REC-SEC-002 | Keep one extensible agent runtime and give the operational and analytical toolsets separate grants. Existing live exposure stays gated. The first slice is executable without an agent, GraphQL, or MCP. |
| DEC-07 / REC-BASE-011 | Use disposable fixtures. Retained-data cutover, safe exposure, and formal resumption of normal development retain their gates. The bounded pilot is its own explicit scope decision. |
| DEC-08 | Preserve the existing synthetic research protocol and comparisons. The E-08 workload is a PIM baseline. It says nothing about analytical or agent latency. |

Use [current task status](remediation-tracker.md), [delivery evidence](tasks/m4.md#rec-test-003), and [workload evidence](tasks/m5.md#rec-test-004) alongside the historical [master plan](../designs/master_implementation_plan_tracker.md).

## Proposed data and service contracts

| Boundary | Grain, ownership, and behavior |
| --- | --- |
| PIM to Bronze | PIM owns [Catalog recovery fact v1](../../contracts/asyncapi/catalog-recovery-fact-v1.schema.json). Use its exact bytes and family key with a separate group, credential, and PostgreSQL sink. Persist topic, partition, offset, event ID, schema version, family sequence, scope, source occurrence time and UTC ingestion time. Distinguish true effective time and source recorded time when supplied by an authorized source. The v1 event supplies `occurredAt` at event construction. It has no separate effective or recorded timestamp or complete product attribute snapshot. Preserve unknowns. Admit late facts through replay with original IDs, quarantine conflicts, and commit durable receipt before offset acknowledgement. Scope and retention are tied to the pilot. |
| Commercial fixtures to Bronze | The analytics owner supplies versioned synthetic orders and returns, campaign spend, inventory observations, and unit economics. Use source record IDs, source effective/recorded times, dataset ID and generator seed. Finance definitions govern prices, costs and allocation. Commercial inputs carry separate provenance from PIM facts. |
| Silver | Reconcile family, SKU, market, channel, campaign and time with explicit source mappings. Use UTC instants and declared local business-day boundaries, whole units and currency minor units with declared currency and allocation rules. Build datasets at SKU × market × channel × business day and publish the as-of time and input watermark. Reveal only facts known at the cutoff. Report missing and late inputs, restrictions and stockouts separately. Observed sales during restricted supply are censored demand evidence. |
| Gold | Version metrics, snapshots, feature sets and model runs. Emit baseline demand with uncertainty when calibration evidence exists. Keep the synthetic spend-response model versioned separately from the baseline. Return dataset and model lineage, definition version, scope, time horizon, freshness and limitations. Report coverage and uncertainty explicitly. |
| Provider to agent | Operational tools use approved PIM commands and scoped reads. Analytical tools read governed metrics and invoke a typed scenario operation with SKU scope, forecast and response versions, spend, horizon and reliable constraint evidence. The server resolves current eligibility, supply and costs. Unknown or withheld authority blocks actionable plans. Return separate total revenue, incremental revenue and incremental contribution after marketing, with a no-campaign baseline and missing-evidence reasons. GraphQL can compose approved reads if justified. MCP can expose tools later. Named PIM and analytics permissions, safe errors, version tokens, and audit/run correlation need paired provider/consumer review before live use. |

PIM owns source facts and current eligibility. The PIM owner coordinates synthetic data and design acceptance. Confirm the Bronze sink and replay operator, metric definitions owner, and retention before activation. The AI integration teammate reviews the semantic contract and consumer evidence before the live adapter is enabled.

## Sequence and acceptance

1. **REC-ANL-002, assessment complete.** The owner selected an independent Kafka-to-Bronze consumer backed by a separate database on the existing PostgreSQL lab instance. Keep the fixed extract as the comparison baseline. The relational replay proof is recorded below.
2. **REC-ANL-001, synthetic Bronze acceptance complete.** The lab reconciled source IDs, replayed offsets and a late gap, and preserved operational delivery while Bronze was paused. The associated [task record](tasks/m6.md#rec-anl-001) gives the run and the persistent activation conditions.
3. **REC-ANL-003, Silver/Gold and forecasting acceptance.** Start with the DEC-08 100 SKU × 365 day pilot and dated holdout. Verify zero future data joins, baseline and same-model ablation, MAE/WAPE and coverage, and reproducible rebuild. Compare unconstrained, stockout and held cases. Demonstrate deterministic scenario calculations and feasibility checks before optimization.
4. **Convergence acceptance.** Evaluate analytical lift on the same holdout, feasibility on held/unknown SKUs and supply limits, agent friendliness on matched generic and semantic interfaces, and decision assistance on goal clarification, assumptions and revision. Treat the CEO's requested 2 million spend and 3 million target as ambiguous until total revenue, incremental revenue or profit is chosen. Run all plans against a common no-campaign baseline. Live agent and production exposure require their own evidence.

## Executable first slice

Run `node analytics/scenario-lab/demo.mjs` and `node analytics/scenario-lab/evaluate.test.mjs`. In the one-SKU fixture, the 2 million spend produces 3 million incremental net revenue and loses 800,000 in incremental contribution under the disclosed synthetic margin and response. The smaller trial also loses money under those assumptions. The evaluator applies supply to the campaign and counterfactual and blocks held or unknown authority. Its eligibility and supply come from the fixture. A server must resolve and revalidate them before serving actual recommendations.

This slice has no database migrations, listeners, routes, model calls or writeback. Its linear response capped at a fixture maximum has no causal or calibrated uncertainty claim. It demonstrates arithmetic and feasibility boundaries. Forecast evidence, measured relational comparison, Bronze ingestion and live agent behavior are later acceptance work.

## Relational assessment results

The owner selected the independent Bronze path on PostgreSQL. The fixed extract remains the control. The test used one synthetic family and SKU. The curated extracts and reconstructed snapshots supplied identical inputs to the same evaluator.

| Cutoff (UTC) | Eligibility | Known sellable units | Unique visible receipts |
| --- | --- | ---: | ---: |
| 08:30 | Eligible | 900 | 1 |
| 10:10 | Withheld | 900 | 2 |
| 10:45 | Unknown pending the missing clearance | 350 | 3 |
| 11:05 | Eligible after the clearance completes the sequence | 350 | 4 |

Native PostgreSQL 16.6 verified the comparison and rejected eligibility on a conflicting duplicate. All 12 scenario outputs matched across the four cutoffs and three plans. The reduced sellable supply made the final campaign add zero fulfilled units. The SQL fixture uses ingest time and source occurrence time to demonstrate visibility, and separate effective and recorded times for supply. It provides evidence for this fixture's boundary conditions. It does not measure live consumer throughput or Kafka recovery latency.

Reproduce against a disposable PostgreSQL 16 database. The transaction uses temporary tables and rolls back:

```bash
set -o pipefail
psql "$LAB_DATABASE_URL" -X -At -f analytics/scenario-lab/relational-comparison.sql   | node analytics/scenario-lab/compare-scenarios.mjs
```

REC-ANL-001 subsequently verified the independent sink and consumer with disposable data. Assign a named operator before persistent activation. Retain the synthetic evidence through course acceptance. Reconsider infrastructure if measured replay backlog, retained storage or point-in-time query latency exceed an approved lab requirement.
