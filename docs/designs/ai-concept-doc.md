# AI Pipeline, Medallion Data Architecture & `springAI-CapstoneProject1` Integration — Architecture Brainstorming Document

* **Companion To:** *PIM Lifecycle State Machine & Event-Driven Resilience Architecture* (Modular Monolith, 2026-11-24)
* **Status:** Draft — Brainstorming & Architectural Alignment
* **Date:** 2026-11-29
* **Scope:** Reconciling the original enterprise AI & Medallion data pipeline vision with the existing Java 21 `springAI-CapstoneProject1` agent framework.

---

## 1. Core Thesis: Why Your Instinct Is Right

Your suspicion is accurate: **dropping `springAI-CapstoneProject1` directly into the PIM without redefining clear runtime boundaries will break the original AI pipeline design.**

The root tension comes from confusing **three fundamentally different workloads**:

1. **High-Speed Deterministic Execution (Milliseconds):** Processing thousands of supplier payloads, bundle masks, and storefront updates without LLM latency or hallucinations.
2. **Probabilistic Reasoning & HITL Orchestration (Seconds to Hours):** Interpreting ambiguous text, calling tools, evaluating confidence, pausing for human review, and synthesizing executive answers.
3. **Analytical Data Engineering & ML Training (Batch / Time-Series):** Archiving immutable historical events, cleaning messy data, training regression/time-series models, and indexing external macroeconomic/news context.

`springAI-CapstoneProject1` is built for **Workload 2 (Orchestration & HITL)**. If you force it to absorb Workload 1 (real-time event translation) or Workload 3 (Medallion ETL and ML training), it will introduce severe latency, token cost spikes, and broken forecasting data. If you instead position it strictly as the **AI Orchestration & HITL Sidecar** sitting *between* your Java 17 PIM Modular Monolith and a dedicated Medallion Data/ML layer, the whole architecture locks together cleanly.

---

## 2. The Original AI Pipeline Vision

The initial AI-friendly PIM concept rests on a foundational rule: **Domain-Driven Design acts as the semantic map for AI, while deterministic software enforces speed, math, and safety.**

### Pillar A: Semantic Context Mapping ("Smart ACL" — Hot Path vs. Cold Path)

In a Costco/Walmart-scale retail chain, suppliers and internal departments never share clean schemas (e.g., vendor sends `disp_sz_cm` and `pack_weight_kg`; PIM expects `screen_size_inches` and `gross_weight_kg` per UOM tier). Hardcoded scripts break every time a new vendor joins, while putting an LLM directly in the live event stream creates catastrophic latency.

The original solution splits translation into two speeds:

* **Hot Path (Deterministic, Milliseconds):** Incoming payloads are checked via schema fingerprint against a Redis cache. Known schemas are transformed in memory using deterministic, pre-generated scripts (e.g., JSONata) via a stream processor.
* **Cold Path (Asynchronous, AI-Driven):** Only *unrecognized* schemas route to a Dead Letter Queue (DLQ). An AI agent wakes up asynchronously, compares the raw vendor JSON to the PIM Ubiquitous Language, generates a deterministic mapping script, tests it in a sandbox, routes uncertain mappings to a Data Steward, updates the Redis cache, and replays the DLQ event into the Hot Path.

### Pillar B: Composite AI Forecasting (The CEO $4M Scenario)

When an executive asks: *"Last year $3M in marketing yielded $2M in revenue. If I pour $4M into Black Friday and Christmas, can we hit $3M?"*—neither a linear calculator ($4M × 2/3 = $2.66M) nor a standalone LLM guessing numbers is acceptable.

The original solution uses **Composite AI**:

1. **Time-Series ML Model:** Calculates the strict statistical baseline (diminishing returns, category elasticity, YoY holiday spikes vs. YTD actuals).
2. **Real-Time Feature Store:** Injects fresh numerical macroeconomic signals (CPI/inflation, interest rates, competitor pricing).
3. **Vector DB / RAG Pipeline:** Retrieves recent qualitative signals (financial news, consumer credit tightening, retail analyst reports).
4. **LLM Orchestrator:** Calls all three tools, adjusts the mathematical baseline using fresh macro/news context, and produces a justified, auditable executive forecast.

---

## 3. The Medallion Data Architecture & PIM Interactions

An AI agent pointed at raw operational databases will fail due to dirty schemas, missing history, and database lock contention. Furthermore, your Modular Monolith's Elasticsearch projections (**CUJ 8: Monotonic Upsert**) intentionally *overwrite* old stock and price versions to keep storefront reads fast—which destroys the historical time series needed for forecasting.

The **Medallion Architecture** solves this by treating Kafka KRaft as an independent, append-only data feed into a decoupled analytical store.

### Layer-by-Layer Interaction with the PIM Modular Monolith

| Layer | Input Sources (From PIM & Enterprise) | Storage & Processing | What Happens Here | Primary Consumers |
| --- | --- | --- | --- | --- |
| **Bronze (Raw Immutable Archive)** | Kafka KRaft topics: `catalog.product.events`, `erp.pricing.events`, `oms.inventory.events`, `compliance.report.events`, plus raw vendor manifests & AI audit events | Object Storage (MinIO/S3) in Parquet / Iceberg format via Kafka Connect sink | Append-only capture of every event exactly as emitted. Zero mutations or deletions. Preserves full history even when Elasticsearch overwrites current state. | Silver ETL jobs; audit replays |
| **Silver (Sanitized & Conformed)** | Bronze archive + PIM Bi-Temporal Financial snapshots (**CUJ 7**: `catalog.financial_attribute_history` using `effective_from` / `effective_to`) | Spark / DuckDB / dbt scheduled ETL pipelines | Deduplicates events, standardizes UTC timestamps, normalizes units/currencies, drops corrupt nulls, and joins historical product attributes `asOf` transaction dates. | Gold ML training; BI reporting |
| **Gold (AI-Ready & Predictive)** | Silver conformed tables + External APIs (macroeconomics) + Scraped retail news | Feature Store (Feast/Redis), Time-Series ML API (XGBoost/Prophet), Vector DB (Milvus/Qdrant/pgvector) | Pre-aggregates YTD vs. YoY sales velocity, trains seasonal elasticity models, computes marketing saturation curves, and embeds current holiday/economic news. | AI Analytics / Forecasting Agent (via MCP tools) |

### End-to-End Business Use Cases Across Both Pipelines

1. **Supplier Schema Onboarding (Cold Path Smart ACL):** A new supplier uploads 5,000 raw SKUs with unrecognized field names. Unknown payloads hit the DLQ, AI generates and caches a deterministic transformation script, and validated records flow into `catalog-context` as `SKU_DRAFT`.
2. **Stale Skeleton Auto-Enrichment (CUJ 5):** `StaleSkeletonAuditReporter` flags SKUs where ERP pricing and WMS stock arrived, but PIM master data is missing after 30 days. An AI agent pulls supplier manifests and `taxonomy-context` mandatory schemas to populate a Shadow Working Revision.
3. **Regional Compliance Remediation (CUJ 1):** California Prop 65 updates trigger `MarketComplianceMap["US_CA"] = RESTRICTED`. An AI agent drafts localized warning labels in `catalog.variant_revision` (`SKU_IN_REVIEW`) while the other 49 states continue selling unhindered.
4. **Omnichannel Feed Rejection Triage (CUJ 4):** Amazon SP-API rejects a listing asynchronously. `syndication-context` passes version-pinned error diagnostics so an AI agent maps Amazon's error code to the offending PIM attribute and proposes a targeted fix.
5. **Executive Budget & Seasonal Forecasting (CEO Scenario):** An executive queries the AI orchestrator for a $4M holiday marketing plan. The agent queries Gold ML baselines, Feature Store inflation metrics, and Vector DB retail sentiment—never touching live PIM PostgreSQL or Elasticsearch.

---

## 4. `springAI-CapstoneProject1`: Capabilities & Architectural Profile

`springAI-CapstoneProject1` is a self-built agent orchestration service targeting **Java 21, Spring Boot 4.0.6, and Spring AI 2.0.0-M8** (leveraging Java 21 Virtual Threads).

### Core Capabilities That Fit the PIM Well

* **Shared Hexagonal Architecture:** Separates `core/` (`domain`, `engine`, `spi`) from `adapters/` (`web`, `llm`, `tools`, `memory`), mirroring your Modular Monolith's strict Clean Architecture discipline.
* **Built-In HITL Suspend/Resume State Machine:** `AgentController` (`POST /api/v1/agent/resume` supporting `APPROVED`, `REJECTED`, and `FEEDBACK`) combined with `JpaMemoryStore.claimSuspendedRun()` (Compare-And-Swap double-click protection) already solves human-in-the-loop pause/resume orchestration (`AWAITING_APPROVAL`).
* **Resilient Structured LLM Extraction:** `SpringAiLlmProvider.structuredRequest()` and `ResilientLlmRouter` already implement multi-tier provider failover, Resilience4j exponential backoff, reasoning-tag stripping (``<think>``), and robust JSON parsing—ideal for extracting typed `AttributeValue` and `Dimensions` records.
* **Dynamic Tool & MCP Discovery:** `McpToolProvider` auto-discovers `McpSyncClient` tools on `ApplicationReadyEvent`, and `JacksonToolRegistry` generates runtime JSON schemas directly from Java records—allowing both PIM APIs and external Python ML/RAG services to plug in dynamically.

### What `springAI-CapstoneProject1` Is *Not* Designed For

* High-throughput stream transformation (thousands of supplier events/sec).
* Batch ETL data sanitization (Bronze → Silver Parquet processing).
* Statistical/ML model training (XGBoost, Prophet, feature engineering).

---

## 5. Comprehensive Gap & Friction Analysis

Introducing `springAI-CapstoneProject1` surfaces **two classes of problems**: immediate code/integration gaps with the PIM monolith, and deeper architectural conflicts with the Medallion & AI pipeline design.

### Part A: The 5 Direct PIM Integration Gaps

| # | Gap | Current State in Both Repos | Risk If Unaddressed | Architectural Bridge |
| --- | --- | --- | --- | --- |
| **1** | **Runtime & Framework Version Clash** | PIM runs **Java 17 / Spring Boot 3.3.0**. AI repo runs **Java 21 / Spring Boot 4.0.6 / Spring AI 2.0.0-M8** (Virtual Threads). | Merging into `backend-java/pom.xml` breaks builds and couples System of Record uptime to LLM runtime instability. | Deploy `springAI-CapstoneProject1` as an independent sidecar container (`ai-sidecar-java/`) with its own DB schema (`ai_agent`), communicating strictly via Kafka + REST/MCP. |
| **2** | **No Kafka Consumer in AI Sidecar** | `spring-kafka` is absent from `springAI-CapstoneProject1`'s `pom.xml`; it only accepts inbound traffic via REST (`POST /api/v1/agent/chat`) and WebSockets. | PIM cannot reactively trigger AI on `ProductCreated`, `ProductUpdated`, or feed rejections without fragile synchronous HTTP calls. | Add a `spring-kafka` inbound adapter (`adapters/messaging/PimKafkaEventAdapter`) in the sidecar, keyed by Kafka `eventId` for idempotency. Strictly exclude `compliance.report.events.qos`. |
| **3** | **Mock Tools & Hardcoded `dummyAgent**` | `CoreToolExecutor` registers mock tools backed by `MockRestController`; `AgentController.chat()` hardcodes `dummyAgent` and `getAllAllowedTools()`. | Agent has no real access to PIM domain contexts and violates least-privilege tool scoping. | Expose PIM read APIs (`catalog`, `taxonomy`, `financials`) via MCP Server for `McpToolProvider`; build a guarded `PimMutationToolExecutor` restricted strictly to Shadow Working Revisions; introduce role-scoped `AgentDefinition` profiles. |
| **4** | **Confidence-Score HITL vs. Static Tool-Flag HITL** | PIM wants routing by confidence score (at least 0.85 auto-enriches; below 0.85 triggers human review). Sidecar triggers HITL via static `requiresApproval = true` on mutating tools, and routes `AgentEvaluator` scores below 0.80 to an internal replan loop. | Either every single high-confidence enrichment gets blocked waiting for humans, or low-confidence extractions leak into PIM unreviewed. | Replace the static boolean with a dynamic `ApprovalPolicyEvaluator`: safety/alignment below 0.80 → internal replan; confidence at least 0.85 (non-sensitive) → auto-write `SKU_IN_REVIEW`; confidence below 0.85 OR Hazmat/Prop 65/Financial → suspend to `AWAITING_APPROVAL`. |
| **5** | **Missing PIM-Side Enablers** | `OutboxEventPublisher` does not yet emit `ProductCreated`; `EnrichRequest` takes plain `Map<String, String>` without provenance; Kafka needs active runtime wiring. | AI cannot be triggered on new items, cannot attach `source`, `confidenceScore`, or `agentRunId`, and could accidentally overwrite human-verified values. | Emit `ProductCreated` via `catalog.outbox_event`; upgrade enrichment/revision DTOs to typed `AttributeProposalDto` with provenance + `baseVersion`; expose `taxonomy-context` required attribute schemas. |

---

### Part B: The 6 Deep Pipeline Conflicts (How It Can Break Your Original AI Design)

This is where your intuition caught the real architectural danger:

1. **Hot-Path vs. Cold-Path Breakdown (The LLM-Per-Event Trap)**
* *The Conflict:* The original Smart ACL design explicitly forbids calling an LLM per product payload at scale—the LLM runs only on *new/unrecognized schemas* (Cold Path) to synthesize a deterministic mapping script cached in Redis. `springAI-CapstoneProject1`, however, is designed as a per-request conversational agent (`chat()`).
* *How It Breaks the Pipeline:* If you subscribe `springAI-CapstoneProject1` directly to `catalog.product.events` for bulk vendor imports of 10,000 SKUs, it will fire 10,000 LLM agent runs, exhausting API rate limits, saturating `JpaMemoryStore`, and blowing past latency budgets.
* *Design Fix:* Separate **Schema-Level Mapping** (Cold Path: triggers `springAI-CapstoneProject1` *only* on unrecognized schema fingerprints from a DLQ to generate/approve a deterministic mapping script) from **Item-Level Semantic Enrichment** (targeted single-SKU events like unstructured copy extraction, Prop 65 remediation, or Amazon rejection triage).


2. **The Polyglot Data Pipeline Split (Java 21 Agent vs. Python Medallion/ML)**
* *The Conflict:* `springAI-CapstoneProject1` is Java 21, whereas Bronze → Silver ETL (Spark/DuckDB/dbt), Gold Time-Series ML (XGBoost/Prophet), and Vector DB ingestion pipelines live naturally in Python (`ai-python/`).
* *How It Breaks the Pipeline:* Trying to build statistical forecasting, seasonality modeling, or Parquet ETL inside Spring AI Java code will yield weak, brittle models and duplicate data-engineering infrastructure. Conversely, building a *second* LangChain/Python agent just for the CEO Forecaster wastes `springAI-CapstoneProject1`'s existing `ResilientLlmRouter`, `AgentEvaluator`, and MCP engine.
* *Design Fix:* Let **`ai-python/` own the Medallion Pipeline + ML/RAG MCP Tool Server**, and let **`springAI-CapstoneProject1` own ALL LLM Agent Orchestration** (both PIM operational agents and the CEO Forecasting Agent) by consuming the Python ML/Feature Store/RAG endpoints as MCP tools via `McpToolProvider`.


3. **Operational vs. Analytical Query Contamination**
* *The Conflict:* Once `springAI-CapstoneProject1` has MCP read tools into PIM's PostgreSQL APIs, it is tempting to let a forecasting prompt query operational PIM tables directly.
* *How It Breaks the Pipeline:* Operational tables lack historical marketing spend, external macro indicators, and pre-aggregated YoY elasticities, and heavy analytical queries risk starving PIM's HikariCP connection pool (violating Guardrail 4 of your TDD).
* *Design Fix:* Enforce strict tool isolation via `AgentDefinition` profiles: operational agents (`pim-enrichment-agent`, `feed-triage-agent`) may only access PIM MCP tools; analytical agents (`ceo-forecasting-agent`) may only access Gold Layer / Feature Store / Vector DB MCP tools.


4. **Split-Brain Human Review & Stale-Approval Collisions**
* *The Conflict:* Your system now has **two approval workflows**: `springAI-CapstoneProject1`'s `AWAITING_APPROVAL` (`POST /api/v1/agent/resume`) and PIM's Shadow Working Revisions (`catalog.variant_revision` in `SKU_IN_REVIEW` validated by `ComplianceEvaluationFacade`).
* *How It Breaks the Pipeline:* If Data Stewards have to monitor two separate UIs, work stalls. Worse, if a steward clicks `APPROVED` in `springAI-CapstoneProject1` 6 hours later after a merchandiser already published a newer version of the SKU, the resumed tool call could overwrite newer live data.
* *Design Fix:* Define a strict division of responsibility: `springAI-CapstoneProject1` is the **Pre-Write Semantic Review Gate** (handling `APPROVED` / `FEEDBACK` / `REJECTED` with `claimSuspendedRun()` CAS protection), while PIM's `VariantRevisionService` + `ComplianceEvaluationFacade` is the **Post-Write Deterministic Compliance Gate**. Persist `baseVersion` (from `variant.publishedVersion`) inside the suspended agent run so PIM rejects stale resumes via **CUJ 4 version-pinned anti-thrashing**.


5. **Dark Agent Memory (Medallion Telemetry Blind Spot)**
* *The Conflict:* `springAI-CapstoneProject1` persists runs, tool calls, evaluator scores, and human `FEEDBACK` solely in its private `JpaMemoryStore`.
* *How It Breaks the Pipeline:* Your Bronze/Silver Medallion Lakehouse never sees which AI enrichments were rejected, which categories have low confidence scores, or what corrections Data Stewards repeatedly provide—cutting off continuous evaluation and auditability.
* *Design Fix:* Emit lightweight, immutable AI audit events (`AiRunCompleted`, `AiHumanFeedbackSubmitted`, `AiMappingScriptApproved`) from the sidecar to a dedicated Kafka topic (`ai.agent.audit.events`) that flows straight into the Bronze Lakehouse.


6. **Missing Inbound Quarantine Boundary (`supplier-context`)**
* *The Conflict:* Your approved Modular Monolith TDD models 6 internal contexts (`catalog`, `compliance`, `dam`, `taxonomy`, `syndication`, `localization`), omitting the raw supplier ingestion/quarantine context from the earlier roadmap.
* *How It Breaks the Pipeline:* Without an inbound quarantine + schema fingerprint check + DLQ, messy supplier feeds have nowhere to land before hitting `catalog-context`'s strict 8-state FSM.
* *Design Fix:* Explicitly decide whether to add a lightweight `supplier-context` (or `ingestion-gateway`) module for the Smart ACL Hot/Cold Path, or scope the Capstone AI pipeline to post-ingestion internal events (`ProductCreated`, Prop 65 compliance masks, Amazon SP-API rejections) + the Medallion CEO Forecaster.



---

## 6. Reconciled 3-Plane Architecture (Brainstorming Target)

Instead of letting `springAI-CapstoneProject1` replace or collide with the Medallion pipeline, split the entire platform into three cleanly isolated planes:

```text
+---------------------------------------------------------------------------------+
| PLANE 1: SYSTEM OF RECORD & HOT PATH (Java 17 / Spring Boot 3.3 Modular Monolith)|
|  [catalog] [compliance] [taxonomy] [dam] [localization] [syndication]           |
|  - 8-State FSM, Shadow Working Revisions (CUJ 1), Bi-Temporal History (CUJ 7)   |
|  - Per-Context Outboxes -> 60s Sweeper -> Kafka KRaft                           |
|  - Sub-2ms Redis Set Masking (CUJ 3) + Deterministic Hot-Path Script Cache      |
|  - Read-Only MCP Facade + Guarded Revision REST APIs                            |
+-------------------------------+-----------------------------+-------------------+
                                | Kafka KRaft Events          | MCP (Read) &
                                | (Excludes QoS Recall Lane)  | Revision REST (Write)
                                v                             ^
+--------------------------------------------------+          |
| PLANE 3: MEDALLION DATA & ML PLANE (Python)      |          |
|  Kafka Connect -> [BRONZE: Raw Parquet Archive]  |          |
|                         | (Batch ETL + CUJ 7)    |          |
|                   [SILVER: Sanitized Tables]     |          |
|                         |                        |          |
|         +---------------+---------------+        |          |
|         v               v               v        |          |
|  [Gold ML Models] [Feature Store]  [Vector DB]   |          |
|  (XGBoost/Prophet) (CPI/Inflation) (Retail News) |          |
|                         |                        |          |
|             [Python Analytics MCP Server]        |          |
+-------------------------+------------------------+          |
                          | MCP Tools (ML/Feature/RAG)        |
                          v                                   v
+---------------------------------------------------------------------------------+
| PLANE 2: AI ORCHESTRATION & HITL SIDECAR (Java 21: springAI-CapstoneProject1)   |
|  - Inbound: PimKafkaEventAdapter (DLQ / ProductCreated / Compliance / Feed)     |
|  - Inbound: REST/WebSocket (CEO Executive Chat + Steward /api/v1/agent/resume)  |
|  - Engine: AgentDefinitionRegistry (Least-Privilege Profiles):                  |
|      1. schema-mapper-agent     (Cold Path DLQ -> JSONata Script -> Redis)      |
|      2. pim-enrichment-agent    (ProductCreated / Skeleton -> Shadow Revision)  |
|      3. remediation-triage-agent(Prop 65 / Amazon Reject -> Shadow Revision)    |
|      4. ceo-forecasting-agent   (Gold ML + Feature Store + RAG -> Forecast)     |
|  - Guardrails: ResilientLlmRouter + AgentEvaluator + Dynamic ApprovalPolicy     |
|  - Memory: Isolated `ai_agent` DB Schema (`JpaMemoryStore` CAS Guard)           |
|  - Telemetry: Emits `ai.agent.audit.events` back to Kafka -> Bronze Lakehouse   |
+---------------------------------------------------------------------------------+

```

---

## 7. Open Brainstorming Questions & Decisions to Make Next

Use these five Architectural Decision Records (ADRs) to lock down scope before writing code:

1. **ADR-1 — Thesis Scope for the Smart ACL vs. Item Enrichment:**
* *Option A (Full Enterprise Scope):* Introduce a `supplier-context` / Ingestion Gateway with schema fingerprinting, Redis JSONata script caching, and a DLQ so `springAI-CapstoneProject1` demonstrates true Cold-Path script synthesis.
* *Option B (Focused Capstone Scope):* Treat PIM's `ProductCreated`, Prop 65 compliance masks (CUJ 1), and Amazon SP-API rejections (CUJ 4) as the AI entry points, avoiding bulk supplier ETL while proving event-driven enrichment, HITL resume, and Shadow Working Revision safety.


2. **ADR-2 — Single Orchestrator (Java 21 + Python MCP) vs. Dual Orchestrators:**
* Should `springAI-CapstoneProject1` orchestrate **both** PIM operational agents *and* the CEO Forecaster (by calling Python Gold ML/RAG via MCP), or should `ai-python/` run its own separate LangChain/LlamaIndex agent for forecasting?


3. **ADR-3 — HITL Source of Truth & UI Surface:**
* When an extraction scores below 0.85, should the Data Steward review it **before** any record hits PIM (inside `springAI-CapstoneProject1`'s `AWAITING_APPROVAL` queue via `/resume`), or should PIM always create a `DRAFT` Shadow Working Revision first and correlate it to `agentRunId`?


4. **ADR-4 — Medallion Infrastructure Weight for Local Development:**
* Full Spark + Airflow + S3 + Feast + Milvus is heavy for a single `docker-compose.yml`. For the thesis demo, would a lean **Production-Faithful Medallion Stack** (Kafka KRaft → MinIO S3 Bronze Parquet → DuckDB/Python Silver ETL → FastAPI + Prophet/XGBoost Gold ML + pgvector/Qdrant RAG exposed via MCP) prove the exact same architecture with a fraction of the RAM footprint?


5. **ADR-5 — Protecting Deterministic SLAs:**
* Confirm the hard negative boundary: What rules will your ArchUnit / CI / Kafka ACL checks enforce so no future developer accidentally wires `springAI-CapstoneProject1` into `compliance.report.events.qos` (Class 1 recalls) or Redis `blacklisted_component_skus` (sub-2ms bundle masking)?