# REC-ANL-003 synthetic experiment

Run from the repository root:

```bash
node analytics/scenario-lab/evaluate.test.mjs
node analytics/forecast-lab/pilot.test.mjs
node analytics/forecast-lab/run.mjs 1
node --max-old-space-size=2048 analytics/forecast-lab/run.mjs 2
bash analytics/forecast-lab/measure-postgres.sh
```

## Protocol

Synthetic generator v1 uses seeds 171, 503, and 997. Day zero is 2026-01-01 UTC and one day is one observation period for Vietnam online. Tier 1 uses 36,500 possible SKU-days per seed and Tier 2 uses 547,500. The generator includes five categories, launch dates, declines, weekly and yearly patterns, restrictions, stockouts, campaign uplift, returns, unit cost variation, late observations, and missing sales. The weak, moderate, and complex environments have respectively zero direct category effect, a category-level shift, and a category-season interaction. The model reads observed records only. Latent demand and campaign uplift are returned separately for simulation checks. No labels are imputed as zero.

The chronological split is 70/15/15 by **target day**. Fit only on training observations available by the training boundary. Validation is reserved; the fixed ridge penalty of one, features, and horizons were chosen before the run. Evaluation rolls the forecast origin daily on the held-out dates with frozen weights, at one and seven days. Lagged observations must be visible by the origin. The weekly baseline uses the latest selected weekday lag that can be observed at that horizon (seven days for h1, fourteen days for h7). The base ridge uses lagged sales, weekly phase, and trend. The matched model adds category, historical lifecycle and launch age from a visible prior record. Ground truth and same-day target availability never enter the features.

The target is observed sales on released, unrestricted, stocked, labeled days with available lag history. Report coverage against all scheduled test SKU-days. Missing, held and stockout counts may overlap. Forecast MAE, signed bias, WAPE and sample counts are exported for each horizon and environment, plus a launch slice. The counts are coverage evidence for censored and missing periods. Forecast error for uncensored latent demand during those periods is outside this run. No calibrated prediction intervals were estimated.

## Observed results

The Docker PostgreSQL 16.16 Bronze integration rerun passed. It reverified the two independent Kafka checkpoints, paused Bronze while the operational projection advanced, and reconciled delivery after restart and a forced sink write failure. Six local scenario and leakage checks passed. The post-forecast test supplied a synthetic current hold, blocked all three plans, and preserved the original forecast version. The scenario response is synthetic. It supplies no causal evidence of campaign effectiveness.

| Tier 2 horizon | Seasonal naïve MAE | Matched model MAE | PIM model MAE | Scoring coverage |
| --- | --- | --- | --- | --- |
| 1 day | 7.55–7.69 | 7.30–7.52 | 7.05–7.23 | 74.8–75.1% |
| 7 days | 7.77–7.93 | 7.66–7.89 | 7.45–7.62 | 74.8–75.2% |

The enriched model improved held-out MAE versus its ablation in all six Tier 2 comparisons. Tier 1 showed a negative result against the seasonal baseline at seed 171 for the seven-day horizon, even though enrichment improved the matched model. This is synthetic feasibility evidence. The [Tier 1 export](evidence/rec-anl-003-tier1.jsonl) and [Tier 2 export](evidence/rec-anl-003-tier2.jsonl) include per-seed metrics, digests, and timings. Each replay regenerated identical observed inputs and reproduced the same models and scores.

| PostgreSQL probe, seed 171 | Rows | Generate and COPY elapsed | Table and index | Indexed as-of join |
| --- | ---: | ---: | ---: | ---: |
| Tier 1 | 36,500 | 0.162 s | 3,547,136 bytes | 16.649 ms |
| Tier 2 | 547,500 | 0.681 s | 50,167,808 bytes | 443.138 ms |

COPY timings include generation and the pipe. The SQL probe is one lag join. The JS export measures the full in-memory feature transform, fit and replay separately. Peak process RSS reached about 1.52 GiB across the Tier 2 run. [PostgreSQL measurements](evidence/rec-anl-003-postgres.txt)

## Frozen holdout coverage

Of 495,000 Tier 2 SKU-day-horizon opportunities, 370,883 scored (74.93%). Mutually exclusive exclusions in precedence order were 0 prelaunch, 19,380 holds, 42,722 stockouts, 21,798 missing targets and 40,217 without lag history visible by the forecast origin. Launches precede the holdout in this generator. All three forecasters score the same population within each seed and horizon. Coverage measures the share of opportunities scored. Prediction interval coverage was unmeasured. [Coverage audit](evidence/rec-anl-003-coverage.jsonl)

| Tier 2 seed | 1-day paired MAE reduction | 7-day paired MAE reduction |
| --- | ---: | ---: |
| 171 | 0.2343 | 0.2101 |
| 503 | 0.2877 | 0.2626 |
| 997 | 0.2421 | 0.2094 |

The weak direct-category-effect slice showed larger gains than the complex slice. Category also proxies generated seasonal patterns. The comparison measures synthetic predictive association and eligible, stocked, observed sales. It cannot identify causal effects or error on latent demand during restricted periods. The frozen exports contain environment and launch slices, signed bias and WAPE. The coverage audit matched regenerated observation digests to the original exports. Use a separate test set for any subsequent tuning.

## Connected lab acceptance

The governed journey used Kafka delivery into independent PostgreSQL Bronze storage and rebuilt Silver and Gold from those receipts and authorized synthetic commercial observations. The snapshots carry receipt IDs, Kafka coordinates, commercial observation IDs, cutoff and model version. An observation recorded late was invisible at the original cutoff. Broker and application restart and replay reproduced the historical snapshot and forecast. A later cutoff reconstructed the hold from the additional receipt. The connected single-SKU journey uses a seven-observation mean forecast. Tier 1 and Tier 2 retain the frozen ridge backtests.

The evaluator compared no campaign, the requested budget and an alternative. A signed, scoped lab identity called the actual PIM availability guard through an in-process test adapter. The feasible pre-hold scenario was withheld while PIM was locked, immediately after the actual hold committed ahead of the projection, and after replay. Unknown SKU and unauthorized identity were checked separately. The earlier forecast remained reproducible. There is no new public endpoint.

The Maven run passed with disposable Docker PostgreSQL and embedded Kafka. The independent Bronze recovery integration and six local scenario and leakage checks also passed.

```bash
mvn -f backend-java/pom.xml -B -Ppostgresql-it verify \
  '-Dit.test=PimProposalSubmissionIT#governedJourneyDeliversAndRecoversTheCommittedEffects' \
  "-Dpim.analytics.script=$PWD/analytics/forecast-lab/rebuild.mjs"
```

## Paired workload probe

Each phase performed 12 signed PIM availability reads and four matched outbox writes. Delivery latency measures elapsed time until the operational consumer passed the expected offset.

| Phase | Read p95 | Write p95 | Delivery p95 | Errors | Elapsed | JVM CPU | Sampled JVM heap | Sampled active PostgreSQL connections |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PIM only | 7.268 ms | 5.988 ms | 46.184 ms | 0 | 856.667 ms | 250 ms | 176,528,024 B | 1 |
| Concurrent | 8.973 ms | 5.024 ms | 38.672 ms | 0 | 1,165.306 ms | 720 ms | 106,670,256 B | 2 |

The worker processed four receipts and four Silver/Gold rebuilds with scenario evaluation in 1,163.843 ms, about 3.44 receipts per second end to end. Node used 34.939 ms CPU and up to 54,480,896 bytes observed RSS. Allocated Bronze storage was 32,768 bytes in both phases. This is a small sequential lab comparison with polling and subprocess overhead. It verifies concurrent progress and cannot establish a production capacity or latency bound. [Raw measurements](evidence/rec-anl-003-concurrent.txt)

Retain PostgreSQL. Reconsider Tier 3 after semantic contract verification and a sustained bounded-memory workload. Persistent deployment and real-agent acceptance retain their existing gates.
