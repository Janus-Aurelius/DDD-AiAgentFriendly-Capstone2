# Analytical stack assessment

Retain the verified PIM and Medallion infrastructure. Propose Python as a replaceable forecasting worker, with Node as the reference until parity and resource measurements justify switching.

| Component | Current technology and rationale |
| --- | --- |
| PIM and Bronze | Java/Spring Boot owns product authority, outbox and event delivery. The lab uses a Java Kafka consumer and JDBC with PostgreSQL receipt, deduplication and watermark SQL. This reuses verified delivery and replay. |
| Silver | Node reconstructs release and restriction history from Bronze receipts and joins dated observations as of each origin. PostgreSQL has a separately measured indexed as-of join. The connected slice still computes features in memory. |
| Gold | Node fits and predicts the bounded one-day ridge, generates versioned artifacts and records training/source lineage. PostgreSQL stores and retrieves by family, SKU and version. A Java integration fixture orchestrates the lab batch. The original connected demo used a separate mean-of-seven baseline. |
| Generation and evaluation | Node provides the seeded generator, separates latent truth, constructs features, fits the matched models and runs accuracy, coverage and replay checks. Shell and SQL drive the storage benchmark. |
| Scenario and tools | Node runs synthetic response and capacity calculations and checks the semantic wire contract. Java tests drive the pinned Spring AI engine offline with deterministic planner/reasoner doubles. |

The checked-in implementation is a disposable, dependency-free Node lab that reused the existing scenario evaluator and standard JSON interfaces. It avoided introducing a runtime or deployment boundary before verifying the end-to-end journey. This rationale is inferred from the code and lab records. No reviewed decision mandates JavaScript for analytics. The ai-python directory is a placeholder.

The analytical methods are hand-written. Ridge solves normal equations and penalizes each supplied column, including the explicit constant. Seasonal naïve, the mean-of-seven baseline, lag features and the metrics also use project code. This keeps the reference easy to run and review. Adding model variants, uncertainty, diagnostics and statistical evaluation would increase maintenance. Normal equations amplify conditioning problems. The Tier 2 process reached about 1.52 GiB peak RSS. The bounded integration also reconstructs history repeatedly and transfers JSON through a subprocess. Benchmark data layout, batching and database transformations before attributing scalability limits to the language. [Frozen experiment and resource evidence](rec-anl-003-experiment.md)

Python would offer maintained numerical solvers, statistical evaluation, modeling and optimization libraries. It adds dependency locking, native numerical backends, a runtime and test matrix, and deployment and supply-chain maintenance. Pin Python, library versions, backend, thread policy and platform metadata. A language change alone cannot establish better throughput or reproducibility.

## Proposed bounded migration

1. Define a worker input of ordered feature rows, labels, prediction rows, cutoff and provenance. Keep scope, point-in-time features, SQL, orchestration and artifact persistence outside the first worker. Preserve the frozen datasets, generator, seeds, chronological protocol and results.
2. Shadow only fit and predict using a maintained ridge implementation. Match the current penalty and explicit constant with automatic intercept disabled. Keep the existing Node worker as the reference and use a distinct model version and artifact identity even at numerical parity.
3. Compare coefficients and predictions with proposed absolute and relative tolerances of 1e-8, combined as absolute difference ≤ 1e-8 + 1e-8 × absolute reference. Check aggregate MAE, WAPE and signed bias to the same proposed thresholds, and require exact row membership, split boundaries, feature ordering, lineage and schema. Start with the bounded two-SKU snapshot, then run the frozen Tier 1/2 inputs in shadow evaluation. Include rank-deficient and high-scale feature cases. Record solver discrepancies, platform metadata and repeated-run results. Do not silently relax tolerances or use the frozen sets for tuning.
4. Compare elapsed time, throughput and peak RSS and verify identical authorization and scenario outcomes, including forecasts near an operational whole-unit boundary. Review the evidence before switching, and retain the JavaScript reference until the new worker can be rolled back and parity is accepted.

Java/PIM, Kafka, Bronze, the existing Silver semantics, PostgreSQL Gold storage, Node scenario evaluation and contract tooling, and Spring AI can stay. The scenario preparation adds a separate opt-in expected-demand policy. SQL feature materialization and model improvement can be evaluated separately. No Python migration, Tier 3 or GraphQL expansion was started.

## Accepted architecture and trial result

The owner approved an isolated fit/predict shadow on 29 Dec 2026. PIM and SQL own the existing source and artifact boundaries. Python is the preferred candidate for new statistical work if reviewed evidence supports it. The JavaScript implementation stays the reference and default. This adds no PIM runtime dependency, no analytical endpoint and no live agent capability.

The trial used Linux x86-64, CPython 3.12.12, NumPy 2.2.6 and scipy-openblas 0.3.29 with one OpenBLAS thread. The lock includes wheel hashes and the worker verifies its runtime and backend versions. NumPy solves the augmented least squares problem with float64 and no fitted intercept. The explicit constant is penalized along with every other feature. The worker receives ordered feature rows and labels only. It owns no filtering, evaluation split, scope, lineage or artifact selection.

| Tier | Ridge fits | Scored predictions compared | Max coefficient difference | Max prediction difference | Max aggregate metric difference |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 12 | 48,984 | 1.61e-11 | 1.51e-11 | 1.14e-11 |
| 2 | 12 | 741,766 | 1.67e-10 | 1.64e-10 | 9.29e-11 |

All comparisons met the approved 1e-8 absolute-plus-relative criteria. Frozen dataset digests and JavaScript result records matched for all six tier/seed combinations. The 1- and 7-day scoring populations and per-condition MAE, WAPE and bias were compared without retuning. Four independent tests passed, including a penalized constant, duplicate columns and an orthogonal high-scale case. In the real PostgreSQL/Kafka lab, the two-SKU run replayed 26 initial training rows. Both implementations retained exact data lineage and their own artifact IDs. Eight forecasts were persisted across both model versions and cutoffs. Exact-version and mismatched-scope reads were checked. [Raw shadow measurements](evidence/rec-anl-004-python-shadow.jsonl)

On Tier 2 the Python child took about 119–202 ms per fit/predict computation and 562–844 ms wall time per model including startup and pipe transfer. Child peak RSS was about 215 MiB. The JavaScript two-model fit/scoring/snapshot probe took about 82–104 ms in process. Its lab-process peak was about 1.51 GiB and includes feature generation and experiment replay. The memory counters cover different processes and workloads and cannot establish a fair memory comparison. The observed transfer overhead favors retaining the in-process reference for the current workload. Measure batching, SQL materialization and release reconstruction independently before selecting a deployment design.

**Recommendation for review.** Keep the tested Python worker available for shadow execution and future model development. Retain the existing default and the deterministic scenario component. A decision to switch should include an equivalent-resource benchmark and the remaining Gold/PIM/external consumer acceptance. Tier 3 and GraphQL remain deferred.

### Reproduce the shadow

On Linux x86-64 with the pinned uv environment:

```bash
uv sync --locked --no-build --project analytics/forecast-lab/python
export PIM_RIDGE_PYTHON="$PWD/analytics/forecast-lab/python/.venv/bin/python"
(cd analytics/forecast-lab/python && OPENBLAS_NUM_THREADS=1 "$PIM_RIDGE_PYTHON" -B -m unittest -v)
node analytics/forecast-lab/run.mjs 1
node --max-old-space-size=2048 analytics/forecast-lab/run.mjs 2
```

For the disposable Kafka/PostgreSQL profile, set the same Python path and run the BronzeIngestionIT selector with the absolute path to analytics/forecast-lab/gold.mjs in the pim.analytics.gold system property.

The first restricted Node-to-Python subprocess run timed out. The approved offline execution passed, and the final offline rerun reproduced both tiers' digests, populations, metrics and numerical differences. The controlled lab therefore needs local subprocess execution with the pinned worker and no live provider.

## Bounded batching benchmark and default decision

The benchmark compares standalone workers on exactly the same frozen, ordered feature/label and prediction data. Each process fits both ridge models for one seed and horizon. Python takes one full feature matrix and slices the base-model columns, so neither matrix nor interpreter startup is duplicated within the batch. The parent launched separate finite JavaScript and Python processes against byte-identical inputs. This comparison covers worker input through result, including startup, parsing, computation, and serialization. Gold persistence and PIM availability were verified separately. It does not establish the end-to-end full-Medallion runtime.

| Tier | JavaScript wall | Python wall | JavaScript compute | Python compute | Sampled JavaScript parent + child RSS | Sampled Python parent + child RSS |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 1, six batches | 66–73 ms | 130–165 ms | 11–13 ms | 13–18 ms | 82–83 MiB | 50–51 MiB |
| 2, six batches | 325–405 ms | 760–967 ms | 103–115 ms | 198–267 ms | 241–257 MiB | 239–251 MiB |

On Tier 2, parsing took 164–216 ms for JavaScript and 413–524 ms for Python. Worker result serialization took 13–16 ms and 42–51 ms respectively. NumPy import took 42–63 ms. Residual wall time also contains interpreter startup, file I/O, transport, and polling. Memory is the sum of sampled process RSS, including the common parent. Shared pages can be counted twice. The largest input was 29.95 MB for both workers. The earlier unbatched Python serialized both matrices and launched two processes. Compared with those earlier runs the batched worker was faster, though that measurement used a pipe and included a different parent harness. Treat the new paired worker timings as the decision evidence. [Raw paired measurements](evidence/rec-anl-004-batch.jsonl)

Across all 12 batches the maximum coefficient-or-prediction difference was 1.67e-10. Repeated Python results were byte-identical, excluding telemetry. The invalid-width test failed with no partial payload. Worker exits and malformed payloads are errors. The adapter terminates timed-out batch processes, and the benchmark does not select a candidate result on failure. The frozen dataset digests and evaluation outputs were independently checked against the previous records. No estimator, materialization or protocol tuning used the test set.

**Proposed default-switch criteria.** Require all approved numerical and known-answer checks, deterministic reruns, stable scoped Gold/lineage, all-or-nothing failure behavior and signed current-authority enforcement. For a drop-in replacement expected to do the same work, require median paired end-to-end wall time within 10% of the current default at the targeted tier, summed peak RSS within the approved workload budget and at most 110% of the baseline, and no violation of the operational latency envelope in the integrated test. Record a repeatable rerun and owner review. A separately approved statistical capability unavailable in the reference may justify a different performance budget. If a replacement passes, freeze the current Node estimator and fixtures for regression and keep one default pipeline.

**Recommendation.** Keep JavaScript as the default and retain Python for new analytical methods and shadow research. Python passed correctness and compatibility. Its measured wall time missed the proposed threshold, and the Tier 2 memory savings were modest. Further work should measure the cost of a compact columnar input or SQL feature materialization and release-history reconstruction independently. No persistent worker or dedicated service is needed for the accepted scope.

Reproduce from the repository root with a writable scratch directory:

```bash
export PIM_RIDGE_BATCH_DIR="$(mktemp -d)"
node analytics/forecast-lab/run.mjs 1
node --max-old-space-size=2048 analytics/forecast-lab/run.mjs 2
"$PIM_RIDGE_PYTHON" -B analytics/forecast-lab/python/benchmark.py "$PIM_RIDGE_BATCH_DIR"
```
