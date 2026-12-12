# Enterprise Retail PIM Backend — Core Architecture, Scope & Codebase Audit Specification

* **System:** Enterprise Product Information Management (PIM) Core Backend
* **Runtime & Architecture:** Java 17 / Spring Boot 3.3.0 Modular Monolith (Hexagonal Bounded Contexts + Kafka KRaft)
* **Guiding Principle:** *Strict Core, Flexible Edges*
* **Document Purpose:** Master reference and technical audit standard to verify whether the current backend implementation is structurally sound, free of DDD anti-patterns, and safely prepared for AI sidecar (`springAI-CapstoneProject1`) and Medallion Data Pipeline integration.

---

## 1. Core Philosophy: "Strict Core, Flexible Edges"

A retail PIM at Costco or Walmart scale is not a CRUD catalog database. It is the **System of Record** that bridges messy upstream procurement with high-velocity downstream omnichannel sales, legal compliance, and executive analytics.

Every architectural decision in this backend follows one central law:

> **Strict Core, Flexible Edges:** Enforce rigid Domain-Driven Design, deterministic state machines, and unambiguous Ubiquitous Language inside the core contexts so neither humans nor AI agents ever have to guess what an entity, attribute, or lifecycle state means. Push schema drift, probabilistic reasoning, and high-speed denormalized reads to the edges.

### What Lives in the Strict Core (Deterministic Plane)

* **Unambiguous Ubiquitous Language:** Every term has one mathematical meaning per context. A `ProductFamily` is a conceptual container; a `Variant` is a physical sellable SKU with a Base UOM (`EACH`) and GTIN-12; a `VariantRevision` is an isolated shadow draft; a `RegulatoryProfile` is a legal state independent of marketing readiness.
* **Guarded Finite State Machines (FSM):** Aggregates reject illegal state transitions in pure Java domain code. Neither a REST client nor an AI agent can force a status change via raw setters.
* **Hard Business Invariants & Concurrency Controls:** UOM prerequisites, concurrent JSONB set holds, version-pinned channel feedback, bi-temporal financial history, and deterministic chunked locking protect master data integrity.
* **Zero AI in Critical SLAs:** Safety recalls (`compliance.report.events.qos`), sub-2ms bundle availability masking (Redis Set), and checkout-facing read models are 100% deterministic.

### What Lives at the Flexible Edges (Adaptive Plane)

* **Flexible Attribute Storage (`JSONB` + GIN Indexes):** Relational tables enforce strict core identity and lifecycle columns, while `JSONB` columns absorb category-specific specifications (e.g., TV `refresh_rate` vs. apparel `fabric_blend`) without `ALTER TABLE` migrations.
* **AI as the External Shock Absorber:** Messy supplier payloads, unstructured marketing copy, Amazon SP-API rejection logs, and regional regulatory updates are absorbed asynchronously by an external AI runtime (`springAI-CapstoneProject1`) over Kafka and MCP/REST—never inside the core Java transaction path.
* **Shadow Working Revision Sandbox:** External AI agents never mutate `SKU_ACTIVE` variants directly. They write proposals into `catalog.variant_revision` (`SKU_IN_REVIEW`), forcing every AI output through the exact same deterministic validation gates as human merchandisers.
* **CQRS Edge Projections:** Storefronts query flattened Elasticsearch documents and Redis Sets rather than executing cross-context SQL joins against PostgreSQL.

### Hard Negative Boundaries (Non-Goals of the Backend Core)

Verify during your audit that none of the following concerns have leaked into `backend-java/`:

1. **No Storefront Search Execution:** PIM projects composite documents into Elasticsearch; it does not own customer full-text search ranking or query routing.
2. **No Physical Warehouse Execution (WMS/OMS):** PIM owns master data, packaging UOM dimensions, and recall event publication—not bin locations, order carts, or carrier intercept calls.
3. **No Binary Media Streaming:** Raw images, videos, and MSDS PDFs bypass the JVM heap via presigned MinIO/S3 URLs.
4. **No LLM Calls or ML Training Inside Core Modules:** No Spring AI, LangChain, or HTTP calls to model providers exist inside `backend-java/`.

---

## 2. Strategic Domain Map & Full Backend Scope

Within a large-scale retail enterprise, the PIM is a **Supporting Business Capability** that orchestrates the bridge between Procurement (Merchandising/Vendors), Supply Chain (WMS/ERP), Legal, and Omnichannel Sales.

Inside your Modular Monolith (`pim-bootstrap`), this capability is decomposed into **6 isolated Hexagonal Bounded Contexts** plus **1 operational bootstrap harness** and **1 explicit inbound boundary** to account for.

| Module / Context | PostgreSQL Schema | Aggregate Root(s) | Core Business Responsibility | Primary Integration Pattern |
| --- | --- | --- | --- | --- |
| **`shared-kernel`** | *None* | *None* (Base primitives only) | Pure Java DDD building blocks (`AggregateRoot`, `DomainEvent`, base exceptions). **Zero Spring/JPA/Redis imports.** | Compile-time library imported by contexts. |
| **`catalog-context`** | `catalog` | `ProductFamily`, `Variant`, `VariantRevision`, `FinancialAttributeHistory` | Core master data, 8-state Variant FSM, 4-state Family FSM, Two-Tier Availability Masks, Hero Variant fallback, Virtual Bundle cascades, Bi-Temporal financials. | Exposes Public Facades (`CatalogRecallFacade`, `CatalogChannelFeedbackFacade`, `CatalogQuarantineFacade`); writes `catalog.outbox_event`. |
| **`compliance-context`** | `compliance` | `RegulatoryProfile` | Evaluates safety/labeling rules (Prop 65, Hazmat/MSDS, EnergyStar), triggers regional masks, dispatches Class 1 safety recalls with zero DB wait. | Exposes `ComplianceEvaluationFacade`; emits `compliance.report.events.qos` (Kafka QoS) and `compliance.outbox_event`. |
| **`taxonomy-context`** | `taxonomy` | `CategoryNode` | Hierarchical category trees (`LTREE` or Closure Table) and **category-level mandatory attribute schemas** (critical for validation and AI extraction). | Exposes `TaxonomyQueryFacade` (batch ID lookups + required attribute schema metadata). |
| **`dam-context`** | `dam` | `DigitalAsset` | Media metadata index, rendition tracking (`THUMBNAIL`, `WEBP`, `4K`), DRM license expiration enforcement, presigned S3/MinIO URL generation. | Exposes `DamQueryFacade`; emits `AssetLicenseExpired` / `AssetLinked` events. |
| **`localization-context`** | `localization` | `RegionalCatalogItem` | Delta/Override storage per market locale (`US`, `CA`, `MX`) and verified `TranslationBlock` copy without duplicating global attributes. | Exposes `LocalizationQueryFacade`; reacts to global product publication events. |
| **`syndication-context`** | `syndication` | `ChannelCatalog` | CQRS composite projector into Elasticsearch, 3-way Readiness Gate (PIM+ERP+OMS), debounced bundle ATP math, Redis Set blacklist hydration, Amazon SP-API report parsing. | Consumes `catalog.product.events`, `erp.pricing.events`, `oms.inventory.events`; calls `CatalogChannelFeedbackFacade` in-process. |
| **`pim-bootstrap`** | *Orchestrator* | *None* | Single deployable Spring Boot binary supporting profile segregation (API vs. Worker), 60s `OutboxReconciliationSweeper`, `TemporalEmbargoScheduler`, `StaleSkeletonAuditReporter`. | Wires modules, runs ArchUnit boundary tests and unified Testcontainers suite. |
| **`supplier-context`** *(Optional / Boundary Gap)* | `supplier` | `VendorSubmission` | Inbound quarantine for raw, unstandardized vendor manifests, schema fingerprinting, DLQ routing for Cold-Path Smart ACL script synthesis. | **Audit decision required:** Either implement as a 7th module or explicitly scope AI intake to internal PIM events (`ProductCreated`, Prop 65, SP-API rejections). |

---

## 3. Expected Backend Functions & Engineering Contracts

Your codebase must demonstrably enforce six technical contracts before it can be considered production-ready and AI-ready.

### Contract 1: Guarded Finite State Machines & Two-Tier Availability

* **8-State Variant FSM:** `SKU_DRAFT`, `SKU_IN_REVIEW`, `SKU_ACTIVE`, `SKU_RESTRICTED`, `SKU_SUSPENDED`, `SKU_RECALLED_LOT_HOLD`, `SKU_DISCONTINUED`, `SKU_ARCHIVED`.
* **Cyclic Remediation (Not a Linear Pipeline):** Supports `SKU_ACTIVE → SKU_RESTRICTED → SKU_IN_REVIEW → SKU_ACTIVE` via Shadow Working Revisions (`catalog.variant_revision`), plus the WMS physical quarantine exit bypass (`SKU_RECALLED_LOT_HOLD → SKU_ACTIVE`) and permanent pull (`SKU_RECALLED_LOT_HOLD → SKU_DISCONTINUED`).
* **4-State Family FSM & "Last Variant Standing":** `FAMILY_DRAFT`, `FAMILY_PUBLISHED`, `FAMILY_SUSPENDED`, `FAMILY_ARCHIVED`. Dropping `activeVariantCount` to `0` automatically adds `NO_ACTIVE_VARIANTS` to `active_suspension_reasons` and suspends the family without clobbering concurrent legal holds (e.g., `TRADEMARK_DISPUTE`).
* **Two-Tier Availability & Deterministic Hero Fallback:** Regional compliance masks (`market_compliance_map`) and channel rejections (`channel_status_map`) mask localized availability while keeping global `lifecycle_state = SKU_ACTIVE`. `ProductFamily.resolveHeroVariant(marketLocale)` deterministically promotes the highest-priority compliant fallback variant.

### Contract 2: Strict Hexagonal Layering & Modular Monolith Isolation

Every context must strictly follow:

```text
backend-java/<name>-context/src/main/java/com/retail/pim/<name>/
├── domain/          # Pure Java models, enums, value objects, domain events, repository ports
├── application/     # Use-case services, commands/queries, public facades, application DTOs
├── infrastructure/  # JPA entities, Spring Data repositories, Kafka adapters, Redis/ES clients
└── presentation/    # REST controllers, HTTP request/response DTOs, exception handlers

```

* **Cross-Context Access Rule:** Context A may import *only* `application/facades`, `application/dto`, or `domain/events` from Context B. Importing another context's `domain/model`, `infrastructure`, or `presentation` packages is a hard architectural violation.
* **Logical Schema Isolation:** Zero SQL Foreign Keys and zero SQL `JOIN`s across PostgreSQL schemas (`catalog`, `compliance`, `taxonomy`, `dam`, `localization`, `syndication`).

### Contract 3: Concurrency, Cascade Bounding & Bi-Temporal Audit

* **JSONB Set Semantics:** Concurrent hold reasons use PostgreSQL JSONB merge (`||`) and key removal (`-`) with `@Version` optimistic locking—never `TEXT[]` arrays or read-modify-write overwrites without version checks.
* **Bounded Chunked Cascades:** `BatchComponentCoordinator` processes parent bundle cascades asynchronously in chunks of 250 with deterministic UUID sorting (`ORDER BY id`) and companion parent-family auto-suspension in the same transaction.
* **Sub-2ms Bundle Protection:** `RedisBlacklistRepository` executes `SADD` / `SMISMEMBER` on `blacklisted_component_skus` with cold-start hydration via `ApplicationReadyEvent`.
* **Bi-Temporal Financial & UOM Audit:** `catalog.financial_attribute_history` uses close-and-insert semantics (`effective_from`, `effective_to = 'infinity'`) so `asOf` historical queries return exact carton dimensions, tax bands, and HSN codes for past dates.
* **UOM Prerequisites:** Transitioning to `SKU_ACTIVE` is blocked unless Base UOM (`EACH`), valid GTIN-12/14, and physical dimensions are populated.

### Contract 4: Per-Context Transactional Outbox & External Event Hygiene

* **No Dual-Writes:** Domain state mutations and outbox rows (`<schema>.outbox_event`) commit inside the same local ACID transaction.
* **Active Recovery:** `OutboxReconciliationSweeper` runs every 60 seconds, replays rows where `completed_at IS NULL`, and marks completion in `Propagation.REQUIRES_NEW`.
* **Anti-Thrashing Version Pinning:** External marketplace rejections (CUJ 4) are checked against `variant.publishedVersion`. Any report where `evaluatedVersion` is less than `publishedVersion` is discarded as stale.
* **CQRS Monotonic Upsert & Readiness Gate:** `ProductReadModelProjector` retains `UNINDEXED_SKELETON` documents until `PimActive`, `PriceInitialized`, and `StockInitialized` are all true, applies monotonic sequence ordering (`incoming.version` greater than `lastProcessedVersion`), debounces virtual bundle ATP updates (5-second window), and evicts Elasticsearch documents on `ProductTombstonedEvent`.

### Contract 5: Kafka QoS Express Lane for Safety Recalls

* Class 1 safety recalls transition the variant to `SKU_RECALLED_LOT_HOLD` and publish `ProductLotRecallInitiatedEvent` directly to `compliance.report.events.qos` with zero database batch wait, supporting the downstream 3-Zone PONR fulfillment contract.

### Contract 6: AI-Readiness Interface Contract (The Seam to `springAI-CapstoneProject1` & Medallion)

For the backend to be **AI-friendly** without letting AI corrupt master data, the core must expose five explicit seams:

1. **Complete Lifecycle Outbox Emission:** `ProductCreated`, `ProductUpdated`, `VariantPromoted`, `ComplianceRestrictionApplied`, and `ChannelFeedRejected` events are emitted reliably to Kafka KRaft so both the AI Sidecar and the Bronze Medallion sink have full visibility.
2. **Typed Provenance on Enrichment/Revision DTOs:** Revision and enrichment requests carry typed `AttributeProposalDto` payloads (`key`, `typedValue`, `unit`, `source` = `HUMAN | SUPPLIER | AI_AGENT`, `confidenceScore`, `agentRunId`, `baseVersion`) instead of untyped `Map<String, String>`.
3. **Human-Verification Precedence:** Core domain logic prevents an `AI_AGENT` proposal from silently overwriting an attribute already locked or verified by `HUMAN` without explicit revision review.
4. **Machine-Readable Category Schemas:** `taxonomy-context` exposes mandatory attribute definitions, allowed units, and value constraints per `categoryNodeId` so the AI extracts against exact domain contracts rather than hallucinating attribute keys.
5. **Version-Guarded Shadow Revision APIs:** `POST/PUT /api/v1/catalog/variants/{sku}/revisions` enforces `baseVersion == variant.publishedVersion` so a delayed Human-in-the-Loop approval from `springAI-CapstoneProject1` cannot clobber newer merchandiser edits.

---

## 4. Master Codebase Audit Matrix

Walk through your repository using the five audit areas below. Mark each item as **PASS**, **PARTIAL**, or **MISSING** and record the exact file paths where gaps exist.

### Audit Area A: Modular Monolith & Hexagonal Boundaries

*Verify architectural discipline before adding any external AI runtime.*

| ID | Audit Check | How to Verify in Your Repo | Expected Standard | Severity |
| --- | --- | --- | --- | --- |
| **A1** | Pure Java `shared-kernel` | Inspect `backend-java/shared-kernel/pom.xml` | Zero Spring, JPA, Hibernate, Kafka, or Redis dependencies (`jakarta.validation-api` max). | Critical |
| **A2** | Pure `domain/` packages | Search `**/domain/**/*.java` for `import org.springframework` or `import jakarta.persistence` | Zero framework or JPA annotations on `ProductFamily`, `Variant`, `RegulatoryProfile`, etc. | Critical |
| **A3** | ArchUnit enforcement active | Run `mvn test -Dtest=ArchUnitBoundaryTest` | Test exists, executes in CI, and actually fails if a forbidden cross-context import is introduced. | Critical |
| **A4** | Facade-only cross-context calls | Search `*-context` for imports of another context's `infrastructure` or `presentation` | Only `application/facades`, `application/dto`, or `domain/events` are imported across modules. | High |
| **A5** | Profile-based role segregation | Inspect `pim-bootstrap/src/main/resources/application*.yml` | Interactive REST API profile and background worker profile (`sweeper`, `scheduler`, Kafka consumers) can be toggled independently. | Medium |

### Audit Area B: Tactical DDD & Aggregate Integrity

*Verify that the Core is truly strict—not an anemic CRUD app wearing DDD folder names.*

| ID | Audit Check | How to Verify in Your Repo | Expected Standard | Severity |
| --- | --- | --- | --- | --- |
| **B1** | No public status setters | Inspect `ProductFamily.java` and `Variant.java` | No `setLifecycleState(...)` or `setStatus(...)`. State only changes via domain methods (`submitForReview()`, `applyRegionalMask()`, `quarantine()`, `promoteRevision()`). | Critical |
| **B2** | Complete 8-state & 4-state FSM | Inspect `VariantLifecycleState`, `FamilyLifecycleState`, and `ProductFamilyStateMachineTest` | All 8 variant states, all 4 family states, cyclic remediation, and all 3 exits from `SKU_RECALLED_LOT_HOLD` are implemented and unit-tested. Legacy `ProductLifecycleState` is deprecated/removed. | Critical |
| **B3** | UOM & GTIN invariant guard | Inspect `UomPrerequisiteValidator` and `Variant.transitionTo(SKU_ACTIVE)` | Transition to `SKU_ACTIVE` throws a `DomainException` if Base UOM (`EACH`), GTIN, dimensions, or primary asset are missing. | High |
| **B4** | Deterministic Hero Fallback | Inspect `ProductFamily.resolveHeroVariant(String marketLocale)` | Excludes variants masked in `marketComplianceMap` for that locale and selects deterministically by `isBestseller` / `displayPriority` / SKU tie-breaker. | High |
| **B5** | Shadow Working Revision isolation | Inspect `VariantRevision` and `VariantRevisionService` | Editing a revision never mutates `catalog.product_variant` until `promoteRevision()` passes `ComplianceEvaluationFacade` and increments `publishedVersion`. | Critical |
| **B6** | Real vs. Stubbed Contexts | Inspect `compliance`, `taxonomy`, `dam`, `localization`, `syndication` modules | Verify none of the 6 contexts are empty shells or returning hardcoded mock data; confirm real domain models, repositories, and facade implementations exist. | High |

### Audit Area C: Persistence, Schema Isolation & Concurrency

*Verify PostgreSQL, Redis, and Elasticsearch schemas match the TDD invariants.*

| ID | Audit Check | How to Verify in Your Repo | Expected Standard | Severity |
| --- | --- | --- | --- | --- |
| **C1** | Zero cross-schema FKs/JOINs | Inspect `infra/db-init/*.sql` and all `@Query` / JPA mappings | Every table lives in its context schema; cross-context links are plain `UUID` columns without SQL `REFERENCES` across schemas. | Critical |
| **C2** | JSONB Set Hold Concurrency | Inspect `FamilyHoldManagementService` and `SuspensionSetConcurrencyTest` | Uses PostgreSQL JSONB ` |  |
| **C3** | Deterministic Bundle Cascades | Inspect `BatchComponentCoordinator` and `BatchCoordinatorChunkingTest` | Chunks of 250, sorted ascending (`ORDER BY id`), with companion parent-family auto-suspension and explicit statement timeout. | High |
| **C4** | Bi-Temporal Financial Audit | Inspect `FinancialMasterDataService` and `FinancialBiTemporalAuditTest` | Updates close previous rows (`effective_to = NOW()`) and insert new rows; `asOf` query returns historical values accurately. | High |
| **C5** | GIN & GiST Indexes Present | Inspect `infra/db-init/*.sql` | GIN indexes on `JSONB` attribute columns; GiST index on `taxonomy` `LTREE` (or proper Closure Table indexes); partial index on `outbox_event (created_at) WHERE completed_at IS NULL`. | Medium |
| **C6** | Binary media bypasses JVM | Inspect `dam-context` controllers and services | Upload/download endpoints return presigned MinIO/S3 URLs; no `byte[]` or `MultipartFile` stored in PostgreSQL. | Medium |

### Audit Area D: Outbox, Event Choreography & Edge Resilience

*Verify asynchronous reliability, sub-2ms protection, and CQRS projection correctness.*

| ID | Audit Check | How to Verify in Your Repo | Expected Standard | Severity |
| --- | --- | --- | --- | --- |
| **D1** | Transactional Outbox Atomicity | Inspect service `@Transactional` methods writing domain + outbox | Aggregate save and `outbox_event` insert execute inside the exact same transaction; zero direct `KafkaTemplate.send()` inside business transactions (except the intentional zero-DB-wait Class 1 recall QoS path). | Critical |
| **D2** | 60s Sweeper & `REQUIRES_NEW` | Inspect `OutboxReconciliationSweeper.java` | Runs on schedule, queries `completed_at IS NULL`, avoids double-publishing via row locking (`SKIP LOCKED`) or idempotent keys, and commits `completed_at` in `REQUIRES_NEW`. | High |
| **D3** | Sub-2ms Redis Blacklist + Cold Start | Inspect `RedisBlacklistRepository`, `RedisBlacklistInitializer`, `BundleRedisMaskingTest` | Uses Redis Set `SMISMEMBER` on `blacklisted_component_skus`; `ApplicationReadyEvent` hydrates Redis from PostgreSQL on startup. | High |
| **D4** | Version-Pinned Anti-Thrashing | Inspect `ChannelFeedbackService` and `ChannelFeedbackAntiThrashingTest` | Rejections where `evaluatedVersion` is less than `variant.publishedVersion` are logged and discarded without mutating `channelStatusMap`. | High |
| **D5** | CQRS Readiness Gate & Monotonic Upsert | Inspect `ProductReadModelProjector` and `ExternalMonotonicSequenceProjector` | Creates `UNINDEXED_SKELETON` when PIM data is absent; enforces `incoming.version` greater than `lastProcessedVersion`; debounces bundle ATP flushes (5s); evicts ES on `ProductTombstonedEvent`. | High |
| **D6** | Kafka KRaft Runtime Active | Inspect `infra/docker-compose.yml` and `application.yml` | Kafka KRaft broker starts cleanly, required topics (`catalog.product.events`, `compliance.report.events.qos`, `erp.pricing.events`, `oms.inventory.events`) are auto-created or provisioned, and consumers bind without errors. | Critical |

### Audit Area E: AI-Readiness Enablers (Pre-Integration Gate)

*Verify the specific seams required before plugging in `springAI-CapstoneProject1` and the Medallion Lakehouse.*

| ID | Audit Check | How to Verify in Your Repo | Expected Standard | Severity |
| --- | --- | --- | --- | --- |
| **E1** | `ProductCreated` Outbox Emission | Inspect `OutboxEventPublisher` and `ProductLifecycleService` | Creating a `ProductFamily` / `Variant` emits a complete `ProductCreatedEvent` (`eventId`, `familyId`, `sku`, `categoryNodeId`, `publishedVersion`, raw attributes) to `catalog.outbox_event` → `catalog.product.events`. | Critical |
| **E2** | Typed Provenance DTOs | Inspect `ProductEnrichmentController.EnrichRequest` and `UpdateRevisionRequestDto` | Uses typed `AttributeProposalDto` (`key`, `typedValue`, `unit`, `source`, `confidenceScore`, `agentRunId`, `baseVersion`) rather than untyped `Map<String, String>`. | Critical |
| **E3** | Human-Verified Precedence Rule | Inspect revision merge / enrichment logic | Domain rule prevents `source = AI_AGENT` from silently overwriting attributes marked `source = HUMAN` without explicit steward promotion. | High |
| **E4** | Taxonomy Attribute Schema API | Inspect `taxonomy-context` REST & Facade layer | Exposes `GET /api/v1/taxonomy/nodes/{id}/attribute-schema` returning mandatory attribute keys, data types, and units so AI extraction targets exact schemas. | High |
| **E5** | Stale HITL Resume Protection | Inspect `VariantRevisionController` / `VariantRevisionService` | Requires `baseVersion` on revision creation/promotion and returns `409 Conflict` if `variant.publishedVersion` has advanced while an AI run was suspended in `AWAITING_APPROVAL`. | High |
| **E6** | Immutable Event Completeness for Bronze | Inspect Kafka event payloads across all contexts | Events carry self-contained domain identifiers, `eventId`, `occurredAt` (UTC), `version`, and changed payload fields so an independent Medallion Bronze consumer can archive full history without calling back into PIM APIs. | Medium |
| **E7** | Inbound Quarantine Decision | Review `backend-java/` module list | Explicitly decide and document whether raw messy vendor ingestion uses a new `supplier-context` (Smart ACL Hot/Cold Path) or whether AI triggers solely from post-ingestion PIM events. | Medium |

---

## 5. Common Mispractices & Red Flags to Hunt For

While auditing your Java files, watch specifically for these ten subtle defects that frequently pass compilation but undermine DDD and AI safety:

| Code Smell / Mispractice | Why It Breaks DDD or AI Readiness | Required Refactor |
| --- | --- | --- |
| **1. JPA `@Entity` placed directly on `ProductFamily` / `Variant` inside `domain/**` | Couples domain invariants to Hibernate proxy behavior, lazy-loading bugs, and database column shapes. | Keep pure POJOs in `domain/model/` and separate `*JpaEntity` + mappers in `infrastructure/persistence/`. |
| **2. Anemic Domain Models (logic inside `@Service`, getters/setters on Entities)** | Allows any new controller, facade, or AI tool endpoint to bypass FSM rules by calling `variant.setLifecycleState(...)`. | Make setters package-private or private; move all guard checks into behavior methods on the Aggregate Root. |
| **3. Plain `Map<String, String>` for product attributes in REST DTOs** | Loses unit typing (`"14 kg"` vs `14.0` + `KG`), provenance (`HUMAN` vs `AI_AGENT`), and confidence scores—blinding audit trails and HITL policies. | Introduce typed `AttributeProposalDto` and `AttributeValue` value objects with explicit units and provenance metadata. |
| **4. Calling `KafkaTemplate.send()` inside a `@Transactional` service** | Dual-write hazard: if PostgreSQL rolls back after Kafka sends, the AI sidecar and Bronze Lakehouse ingest phantom events. | Write to `<schema>.outbox_event` in the same DB transaction and let the sweeper/relay publish to Kafka. |
| **5. Missing `FOR UPDATE SKIP LOCKED` in `OutboxReconciliationSweeper**` | If you run two `pim-bootstrap` worker instances, both sweepers pick up the same uncompleted outbox rows and publish duplicate events. | Add `FOR UPDATE SKIP LOCKED` to the sweeper's native SQL query and ensure Kafka consumers are idempotent on `eventId`. |
| **6. Using `ProductLifecycleState` (4 linear states) alongside `VariantLifecycleState` (8 states)** | Dual state fields drift out of sync, causing AI agents and compliance facades to read contradictory statuses. | Migrate all callers to `FamilyLifecycleState` + `VariantLifecycleState` and remove or strictly derive legacy status fields. |
| **7. Synchronous HTTP calls to external systems inside PIM write transactions** | Calling Amazon SP-API, ERP, or the AI sidecar inside a PostgreSQL transaction holds DB connections open under load and causes HikariCP starvation. | Keep PIM write transactions strictly local; communicate externally via Kafka KRaft events or async outbox workers. |
| **8. Overwriting `financial_attribute_history` rows with SQL `UPDATE**` | Destroys historical carton dimensions and tax bands, corrupting CUJ 7 freight audits and causing data leakage in Gold ML forecasting models. | Strictly enforce append-only close-and-insert (`effective_to = NOW()`, insert new row with `effective_to = 'infinity'`). |
| **9. Relying on `Catalog` to query `Compliance` or `Taxonomy` tables via native SQL JOIN** | Breaks schema isolation and destroys your ability to extract a context into a microservice later. | Fetch foreign context data exclusively via batch methods on Public Application Facades (e.g., `TaxonomyQueryFacade.getNodesByIds`). |
| **10. Allowing AI tools to call `promoteRevision()` or `approve()` directly** | Turns probabilistic LLM extraction into an unguarded write to live `SKU_ACTIVE` storefront data. | Restrict AI write access exclusively to `create_working_revision`, `propose_enrichment`, and `submit_for_compliance` (`SKU_IN_REVIEW`). |

---

## 6. Readiness Gate: "Go / No-Go" Before Connecting AI

Use this two-tier gate to decide when to freeze core backend refactoring and begin wiring `springAI-CapstoneProject1` and the Medallion pipeline.

### Tier 1 — Core Backend Complete (Must Be 100% Green)

* `mvn clean verify` passes across all modules in `backend-java/`.
* `ArchUnitBoundaryTest` passes with zero suppressed rules.
* All 7 Testcontainers integration suites (`BundleRedisMaskingTest`, `BatchCoordinatorChunkingTest`, `ChannelFeedbackAntiThrashingTest`, `RecallQosDispatchTest`, `CqrsMonotonicUpsertTest`, `FinancialBiTemporalAuditTest`, `ProductTombstoningTest`) pass against real PostgreSQL, Kafka KRaft, Redis, and Elasticsearch containers.
* `docker-compose up` cleanly boots all schemas, indexes, Kafka topics, and `pim-bootstrap` with zero manual SQL patching.

### Tier 2 — AI-Integration Ready (Must Be Green Before Connecting Sidecar)

* `ProductCreated` and `ProductUpdated` events are verified arriving on `catalog.product.events` in Kafka KRaft via `catalog.outbox_event`.
* Revision/Enrichment APIs accept typed provenance (`source`, `confidenceScore`, `agentRunId`, `baseVersion`) and reject stale `baseVersion` submissions with `409 Conflict`.
* `taxonomy-context` exposes category attribute schemas via REST/Facade for MCP tool discovery.
* An OpenAPI spec (`contracts/openapi/`) and AsyncAPI event contract (`contracts/asyncapi/`) reflect the actual implemented endpoints and Kafka payloads so `springAI-CapstoneProject1` and the Medallion Bronze consumer bind to verified contracts rather than assumptions.