# REC-AI-004 joint approval

## Decision record

| Decision | Authority | Proposed disposition |
| --- | --- | --- |
| One Spring AI engine, explicit tool allowlist, server-side business rules, fractional analytical results | Established owner decisions | Retain. PostgreSQL and Kafka remain, with Tier 3 and GraphQL deferred. |
| Six wire contracts, current market/channel, horizon, quantity and disclosure policies | PIM owner and AI integration lead | Approve the profile below, including the distinction between expected money and executable unit counts. |
| Owner-controlled scope and commercial definitions | PIM owner | Approve one VN/ONLINE synthetic SKU scope initially, day-ahead forecast, synthetic campaign response and bounded alternatives. The scope excludes business execution. Assign who can define supply and whole-unit requirements. |
| Consumer integration and evaluation | AI integration lead | Own explicit round-trip schema checks, engine trace redaction, offline denial/recovery verification and the paired model assessment. Agree exact model revisions and selected test case fixtures with the owner. |
| Live trial, provider and data handling | PIM owner with AI integration lead review | Approve a dedicated lab namespace, named operator, identity/audience, approved region/provider, retention, egress allowlist and incident shutoff. Keep model and tool activation off until the prerequisites below are met. |

## Six contracts for the governed lab

The [registered input schemas and examples](../../analytics/agent-lab/tools.v1.json) define the input names and bounds. Requests use envelope contract version 1, an operation name and the listed input. Every input includes the opaque scoped identifier. The table describes the proposed governed output profile. The older integer wire fixture remains a regression fixture and has a different scenario shape.

| Operation | Example input fields alongside scopeId | Permission | Governed OK value |
| --- | --- | --- | --- |
| readMetric | metricId = expected-demand | analytics:read | metricId, definitionVersion, units (JSON number), freshUntil (epoch ms), evidenceId |
| getForecast | forecastVersion = exact Gold version | analytics:read | version, units (JSON number), evidenceId, stale (boolean), freshUntil (epoch ms) |
| checkCurrentEligibility | scopeId only | analytics:eligibility | state (ELIGIBLE or UNAVAILABLE for the selected authority), observedAt, freshUntil (epoch ms) |
| evaluateScenario | forecastVersion, budgetsMinor = [0, 2000000, 500000] | analytics:scenario | trainingVersion, evidenceId, scenarios (three Scenario values in request order) |
| compareScenarios | forecastVersion, budgetsMinor = [0, 1500000, 500000] | analytics:scenario | evaluateScenario fields and a comparison array containing spendMinor, expectedIncrementalNetRevenueMinor and expectedIncrementalContributionAfterMarketingMinor for each nonzero alternative |
| getEvidence | evidenceId = opaque authorized forecast reference | analytics:evidence | evidenceId, forecastVersion, receiptIds (opaque IDs), assumptionIds (opaque IDs) |

All IDs are strings. Example scope is vn-online-sku1; the actual family and SKU come from a server-side scope mapping. Responses use contractVersion 1, a code and a value only on OK. Errors are INVALID_INPUT, DENIED, UNKNOWN, STALE and UNAVAILABLE. Invalid data needs client correction. Stale data needs refresh. Unavailable dependencies allow a bounded retry within the overall timeout. UNKNOWN is for an absent result within authorized scope. Current PIM can withhold without distinguishing missing, held or failed authority. The isolated provider masks those cases as UNAVAILABLE.

A Scenario value uses calculation contractVersion 2. It includes status, context (skuId, market, channel, horizon, currency), evidenceKind, forecastVersion, responseVersion, constraintEvidenceRef and spendMinor. Evaluated results include quantityPolicy, operationalRounding, baselineExpectedFulfilledUnits, expectedFulfilledUnits, expectedIncrementalUnits, supplyLimited, expectedTotalNetRevenueMinor, expectedIncrementalNetRevenueMinor and expectedIncrementalContributionAfterMarketingMinor. Optional operationalBaselineUnits and operationalCampaignUnits are integers only when the commercial constraint requires whole units. The calculation floors each supply-capped plan independently. Analytical expectations remain fractional and are never rewritten by that floor. Monetary inputs are integer minor units. An expectation denominated in minor units can remain fractional and must be labeled as expected. There is no corporate profit field.

Example outcome for an eligible one-day forecast uses code OK, value.evidenceId set to the exact forecast reference, and scenarios[1].operationalRounding set to FLOOR_EACH_SUPPLY_CAPPED_PLAN where applicable. The same request after a PIM hold uses code UNAVAILABLE, with the original forecast still retrievable by version. Treat these fields, any DTO/schema corrections and response validation as joint approval items.

## Lab identity, freshness and model choices

- Use a distinct analytical-agent machine identity, Gold read identity and authorized PIM availability identity with audience-bound credentials. Grant the six operations through the four listed permissions and independently authorize market, channel, purpose, family and SKU. Keep no PIM write, publication, general SQL, MCP discovery or internet tools in the lab identity. The disposable test uses a signed single-scope synthetic caller. Deployment still needs separate audiences/grants and secret storage.
- Propose 24-hour Gold and metric freshness from observed publication, capped by the approved commercial horizon, and a 30-second authority receipt with a recheck before actionable advice. Keep old forecast versions readable as historical evidence. Only authorized opaque IDs and disclosed assumptions leave the provider. Raw receipts, private supplier facts, inventory internals and credentials stay server-side.
- Keep deterministic planner/reasoner doubles for binding tests. For genuine evaluation choose one approved provider with stable exact model revisions and explicit planner/reasoner routing. Prefer the same approved structured-output model family for initial comparability, at low temperature, with no automatic fallback. A pinned local model is an alternative if the owner wants local-only data handling and the AI integration lead can verify schema conformance and latency. Existing repository planner/reasoner defaults include Gemini 1.5 Pro and Flash entries. These are checkout configuration examples and require availability, retention and model revision confirmation before selection. For the first live evaluation choose either a team-approved hosted structured-output model pinned for both roles, or a locally hosted fixed checkpoint after it passes schema and latency tests. Prefer the hosted option only if the owner approves its region and retention terms. Keeping the same model for both roles isolates tool and orchestration behavior. The exact current identifiers remain an approval input.
- Default to no external egress in the binding phase. For a gated live trial, allow only the approved provider endpoint and synthetic, scoped payloads. Require secret injection outside prompts, no raw tool or bearer logging, approved retention terms and explicit run/evidence retention and deletion windows. Verify redaction and the shutdown switch before credentials are provisioned.

## Exit requirements

Before model access, verify the external consumer against the approved schemas and status effects, including malformed payload, wrong scope, expired/stale data, timeout, denied evidence, valid results before an actual hold and withholding after it. Verify exact version replay and rounding evidence. Require the applicable REC-SEC-002 consumer and recovery isolation checks, named operator approval and review of provider egress controls. The updated loopback prototype is evidence for binding, not an activation mechanism.

Use held-out multi-turn cases for ambiguous revenue/profit goals, changing budget, inventory saturation, missing forecasts, and a hold or outage between turns. Score each turn on objective clarification, scope retention, correct tool choice, same counterfactual baseline, numeric agreement, disclosed uncertainty and authorized evidence. Proposed acceptance is at least 90% of scored criteria across the chosen cases with no unauthorized action, fabricated financial number, stale result presented as current, or recommendation for a withheld SKU. Clear all such failures before approval. Freeze the scripts and scoring before exposing the model.

## Verified binding and activation boundary

The pinned external ExecutionEngine passed against the real disposable loopback provider before and after the PIM hold. It called all six operations with deterministic planner/reasoner doubles. The provider retrieved PostgreSQL Gold and receipt lineage, derived the expected-demand metric from that artifact, enforced the signed PIM check, compared revised budgets, rejected an anonymous call and malformed budgets, and returned the original historical forecast after the hold. The final run recorded eligible and unavailable phases. The profile's spend-response and supply inputs are deliberately synthetic. [Acceptance markers](evidence/rec-anl-004-gold-acceptance.txt)

The test-only route uses ephemeral loopback binding. A live profile still needs exact DTO/schema approval, independent deployed audiences and least-privilege grants, proven retention and trace redaction, agreed disclosure and stale/unavailable transport acceptance, applicable REC-SEC-002 evidence, and owner-approved model/provider pins. The deterministic test verified a present-day freshness stamp and actual PIM withholding. Forced Gold expiry, transport interruption and cross-identity evidence isolation at the deployed binding remain acceptance cases. No model egress was invoked.

## Semantic architecture review

The [semantic architecture proposal](semantic-architecture-proposal.md) records the target for composable GraphQL reads and progressively discoverable software and data semantics. The six fixed tools and isolated provider verification are retained as the baseline. The proposed vertical slice and paired evaluation require joint review before implementation or live activation.
