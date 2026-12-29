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
