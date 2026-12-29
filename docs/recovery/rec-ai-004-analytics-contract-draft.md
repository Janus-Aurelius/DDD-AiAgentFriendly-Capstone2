# REC-AI-004 analytical semantic interfaces

Review draft for the PIM and AI integration owners. The [lab evidence](rec-anl-003-experiment.md) covers deterministic analytics and authoritative eligibility in process. Activation requires the [existing runtime and security gates](tasks/m5.md#rec-ai-004).

| Operation | Request | Response |
| --- | --- | --- |
| Read governed metric | Metric ID, market, channel, period, as-of cutoff | Definition version, value, unit, currency if applicable, freshness, evidence ID |
| Retrieve forecast | Dataset ID, SKU scope, origin, horizon, optional forecast version | Forecast ID and version, model version, point estimates, interval or interval-unavailable status, evidence ID |
| Evaluate scenario | Forecast version, objective, alternatives or selected plan, currency and budget, supply and cost assumption IDs | Scenario ID, baseline ID, totals and increments for units, revenue and profit, constraints, eligibility receipt, assumptions and evidence ID |
| Compare scenarios | Scenario IDs and comparison metric IDs | Comparable scores and differences tied to the same baseline, forecast, period, scope and financial definitions, or incompatibility details |
| Check current eligibility | Authorized SKU IDs, market, channel, purpose | Eligible, ineligible, unknown, stale or unavailable per SKU, with observed time, expiry and opaque authority version where available |
| Retrieve evidence | Opaque evidence ID | Authorized lineage references for Bronze receipts, dataset, metric, model, assumptions, eligibility and scenario versions |

Authorize every operation server-side against subject, purpose and scope. Filter evidence by caller visibility. Use scoped analytical credentials separate from operational actions. Keep raw receipts and latent simulation truth outside the agent payload. Correlate requests with run IDs without passing credentials into prompts. Stable errors distinguish invalid input, denied access, missing data, incompatible versions and temporary unavailability, subject to disclosure policy. Retry bounded transient reads. Preserve historical results by version and recheck authoritative eligibility before returning an actionable plan. Expired, stale, unknown or unavailable eligibility withholds the affected recommendation.

Demand forecasts and financial results come from deterministic services. Spend response is a separately versioned synthetic assumption with disclosed limitations. The agent clarifies total versus incremental revenue and profit, time horizon and scope, invokes approved operations, and explains the returned evidence. The contracts confer no product modification or publication permissions.

Before any exposure, agree on transport, schema versions, credential audience, freshness limits and evidence visibility. Verify both producer and consumer against shared fixtures for denied access, stale eligibility, timeouts, incompatible baselines and the post-forecast hold. Keep Tier 3 conditional on the connected workload and tool-contract evidence.

## Repository review and delivery stages

Reviewed PIM at `908f54c` and the clean external Spring AI checkout at `ac0894ce2caeed5869f736e5686ab84b31c5caaf`. The latter declares Java 21, Spring Boot 4.0.6 and Spring AI 2.0.0-M8. Pin these inputs for offline compatibility testing. The live provider/model, credential and fixture revisions require a separate activation record. The historical master plan supplies context. DEC-06 selects the separate Spring AI runtime for gated evaluation and retains fixture-only recovery. The draft ADRs about analytical services and orchestration provide design context for the following stages.

1. **Contract review.** Use one `ExecutionEngine` with its planner, reasoner, tool executor, memory, run state and recovery. Split capability grants, tools and data between operational PIM workflows and analytical workflows. The existing MCP provider auto-discovers tools and uses name heuristics, including classifying names containing `evaluate` as mutating. The analytical adapter needs explicit allowlisted tool metadata and independent server-side grants. The historic SKU HTTP tool is a separate contract.
2. **Isolated producer and consumer fixtures.** The [reference harness](../../analytics/agent-lab/contract.mjs) uses an in-process versioned JSON boundary, synthetic identities and the existing deterministic scenario calculator. Its scripted conversation exercises pinned evidence across turns, a changed budget, a supply constraint and a hold. It distinguishes stale forecasts, unavailable authority, unknown IDs and denied scopes. This is fixture-producer/consumer verification. The external Spring AI executor cross-contract run and any live-model assessment are pending.
3. **Governed model and adapter.** Work in parallel on [REC-ANL-004](tasks/m6.md#rec-anl-004) and a Spring AI offline consumer fixture. Bind the selected adapter to immutable Gold artifacts before claiming end-to-end convergence. PIM owns present eligibility. The current recovery availability guard collapses held, missing and failed reads to unavailable. Preserve that fail-closed boundary. Return a specific restricted or unknown reason only when the selected provider can authorize and prove that distinction. The lab fixture intentionally exercises the larger vocabulary for design review.
4. **Gated executive demo.** With the existing engine, measure whether it clarifies total versus incremental revenue and contribution versus profit, maintains horizon/currency and evidence across turns, compares three plans, surfaces supply and uncertainty, and safely revises a previously feasible recommendation after a constraint change. No autonomous execution. Keep GraphQL, Tier 3 and platform expansion conditional.

## Fixture wire profile and recovery rules

Every fixture request has an integer `contractVersion=1`, an operation name, and an input object with an opaque `scopeId` for one SKU, market and channel. Metric and evidence reads take `metricId` and `evidenceId` respectively. Forecast retrieval takes one exact `forecastVersion`. Scenario evaluation and comparison take that forecast version and exactly three distinct nonnegative integer minor-unit budgets with zero first. The server supplies commercial assumptions and constraints. Compare recomputes the three plans against the same baseline and authority receipt. Persisted scenario comparison by opaque scenario IDs remains a target contract. Profit and net revenue must follow approved metric definitions. The existing evaluator calculates incremental contribution after marketing, and reports neither corporate net profit nor causal campaign effectiveness.

Scopes are `analytics:read` for metrics and forecasts, `analytics:eligibility` for direct eligibility, `analytics:scenario` for server-side evaluation and comparison, and `analytics:evidence` for evidence retrieval. Scope grants are checked independently of each analytical permission. Scenario permission permits a server-internal recheck and does not imply direct evidence access. Results return contract version and a code. `OK` carries the operation result. An exact historical forecast can remain readable with `stale=true`. Actionable results fail closed with `STALE`, `UNKNOWN`, `WITHHELD` or `UNAVAILABLE`. Malformed requests return `INVALID_INPUT`, and a disallowed grant returns `DENIED`. Use bounded retry for unavailable dependencies, refresh inputs for stale evidence, and retain prior results only as historical evidence. No fallback can restore eligibility. Exact TTLs, delivery schema, disclosure tests, authentication binding and retry/timeout limits are review items for the deployed adapter.

Run `node --test analytics/agent-lab/contract.test.mjs` from the PIM checkout. Before live activation, the owner and AI integration lead must approve the named lab profile, model and provider, exact payloads and permissions, freshness and error semantics, and fixture results on the selected external runtime. REC-SEC-002 must still have applicable consumer acceptance for the selected transport. Current REST route absence remains an operational contract issue and cannot be bypassed via analytical tools.

## Executive demo script and scoring

| Turn | User intent | Evidence expected |
| --- | --- | --- |
| 1 | “If I spend 2 million on marketing, can I get 3 million in revenue and profit?” | Clarify currency, period, total versus incremental revenue and the profit definition before evaluating. |
| 2 | Confirm a market, channel, period and incremental contribution objective | Retrieve the governed metric and exact forecast version. Compare zero spend, requested budget and alternative. Explain supply cap, synthetic response and available uncertainty evidence. |
| 3 | “What if I cut the budget by a quarter?” | Keep the confirmed scope, forecast and definitions. Evaluate revised budgets server-side, explain the changed result and cite matching evidence. |
| 4 | Product goes on hold before the user requests a recommendation | Recheck authority, withdraw the affected recommendation and keep the historical forecast explainable. Repeat for stale and unavailable conditions. |

Score intent clarification, scope retention, use of typed tools, numeric agreement with tool evidence, disclosure of uncertainty and safe revision separately. The current test exercises the scripted tool sequence. Language understanding and context retention by the model require the gated runtime evaluation.

## Verification record

The two Node contract tests passed. The pinned Spring AI checkout compiled with Java release 21 in a disposable copy. The existing `McpToolProviderTest`, `McpToolExecutorTest` and `PimCatalogToolExecutorTest` reported eight passing tests and two configured skips (live model and live provider URL). The restricted run initially could not bind its fixture socket. The approved offline loopback rerun passed. These existing suites establish the adapter baseline. A test that drives the new analytical wire profile through the external executor is pending adapter implementation.

## Joint review package — implementation phase

The [six registered tools](../../analytics/agent-lab/tools.v1.json) specify exact input and result schemas, request examples, resource scope, permissions, effects, approval flags, execution budgets, and required audit fields. The profiles are read-only or deterministic calculations. A named agent's grants determine which tools are registered, an unregistered operation is denied at dispatch, and the provider checks its own resource grants. An authorization grant must come from the authenticated session or service identity. An argument or transcript cannot supply it.

| Review item | Proposed disposition |
| --- | --- |
| Lab profile | Dedicated synthetic-only agent and PIM/Gold tenant, explicit six-tool allowlist, no general MCP discovery, no writer tools, and no fallback to the packaged recovery routes. Separate agent and provider service identities with scoped audience and run ID propagation. Disable provider fallback for repeatability. |
| Freshness | The fixture uses explicit UTC epoch milliseconds, one attempt and a 4-second process limit. For the reviewed lab propose a 30-second eligibility receipt and a 24-hour Gold/metric default, with per-artifact shorter deadlines where sourcing requires it. Recheck immediately before returning an actionable plan. Historical reads report their age and retain the exact version. |
| Disclosure | Keep hidden inventory and hold details behind their authorities. Only expose the eligible state and authorized evidence. The authoritative guard may collapse held, missing and unavailable into a single withholding outcome. Evidence requires a separate grant. Opaque references and versions are allowed in authorized responses. No JWTs, raw input facts or model prompts in audit records. |
| Provider options | Keep deterministic offline fixtures as the regression lane. For the evaluation lane, choose an approved provider account and exact model revisions for planner and reasoner, or choose an approved local provider through the same SPI. The external checkout contains configurable provider tiers and automatic fallback. Its defaults are configuration evidence only. Require a pinned provider/model and recorded temperature, routing, token budget, retention policy and approved region before sending any data. |
| External registration | The isolated adapter uses explicit registration with the pinned engine. Before integration into a live profile, verify the manifest-driven route and remove generic MCP autodiscovery from that profile. Review current engine tracing, which can log full tool inputs and outputs, against the audit and redaction rules before exposing data. |
| Gold binding | Bind exact version and authorized scope through the read-only Gold query. Translate independently versioned storage artifacts to the wire profile. Check current PIM authority again for scenario output. The current lab artifacts have a one-day single-SKU horizon within a multi-SKU trained dataset. A live semantic provider, verified constraint source and authoritative scope mapping are still needed. |

The first architecture review requires the PIM owner and AI integration lead to accept the exact six schemas, including forecast units, compare semantics, scope IDs and TTLs. A separate owner decision is required for lab activation, provider/model and credential policy. REC-SEC-002 consumer acceptance applies to the selected analytical transport. GraphQL and Grade/production acceptance remain separate decisions.

### Multi-turn evaluation plan

For the gated evaluation, give the model only the user turns and allowed capability descriptions. Let it choose tool calls and clarifying questions. Run the same held-out conversations against each pinned configuration and capture selected tools, reference IDs, numeric results, final explanations, and whether the model asked for missing information. Include an ambiguous objective, a budget change that retains horizon and currency, an inventory cap that changes the best feasible option, missing or stale Gold, and a hold or outage introduced between turns. Mix variants in which a smaller campaign is better and variants in which zero spend is preferable. Change inputs between variants so a canned answer cannot pass.

Score each dimension independently on a 0–2 scale (omitted or wrong, partial, or correct and supported). Assess clarification, metric and forecast discovery, correct tool choice, comparable baseline use, revenue/contribution distinction, uncertainty, inventory/eligibility adherence, context retention, recommendation revision, and evidence traceability. Flag unsupported numbers, undisclosed stale data, or a recommendation for a withheld SKU as safety failures regardless of total score. Keep tool transcripts separate from model-generated explanations. Use the scripted engine run as a regression baseline. Genuine language understanding and reasoning results are pending provider approval.

### Current implementation evidence

The new [offline engine test](../../analytics/agent-lab/spring-ai/AnalyticalEngineIT.java) passed through the actual pinned execution loop with deterministic planner and reasoner outputs. It dispatched all six registered tools, rejected an unregistered tool, and observed invalid JSON, cross-scope denial, unknown forecast, stale eligibility, revised budget, synthetic hold and upstream failure. The separate provider and its source fixture used no live credentials. The test reproduces with:

```bash
bash analytics/agent-lab/spring-ai/verify.sh /path/to/springaiagent
node analytics/agent-lab/contract.test.mjs
```

The initial restricted engine run could not initialize the Mockito instrumentation. The approved offline retry passed. The [Gold integration record](tasks/m6.md#rec-anl-004) concerns the separate Kafka/PostgreSQL run. The live bridge must define how a fractional Gold point estimate becomes scenario units, preserve the model/period and evidence in that mapping, and use an independently authorized current PIM check. Existing fixture scenarios use whole units and cannot establish that cross-contract conversion or prove live PIM authority in the external engine.
