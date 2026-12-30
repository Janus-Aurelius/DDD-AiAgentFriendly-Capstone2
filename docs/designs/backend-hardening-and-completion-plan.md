# Backend Hardening, Contract Sync & Infrastructure Completion Plan

> **Historical snapshot.** This page preserves its original scope and evidence. See the [live recovery tracker](../recovery/remediation-tracker.md) for current progress and the verified runtime.


> **Scope:** Complete all remaining backend Java modules, database schemas, REST/AsyncAPI contracts, tests, and local Docker infrastructure.  
> **Explicitly Out of Scope (Deferred):** `ai-python/` (Phase 3 Python AI Agent) and `frontend/` (Phase 6 Merchandising UI).  
> **Baseline Verification:** `mvn test` across 9 Maven modules (131 passing tests as of 2026-11-29).

---

## Target Architecture & Completion Goals

1. **Runtime & Persistence Integrity:** Eliminate all remaining `ConcurrentHashMap` / in-memory-only repositories in production profiles, unify Transactional Outbox schemas and sweepers across all 6 domain schemas, and verify full Spring Boot startup via `@SpringBootTest`.
2. **Feature & Test Parity Across All Bounded Contexts:** Bring `dam-context`, `localization-context`, and `taxonomy-context` up to the same REST controller + automated test coverage standard as `catalog-context`, `compliance-context`, and `syndication-context`.
3. **Edge & Infrastructure Parity:** Provision Redis and Elasticsearch in `infra/docker-compose.yml`, wire real MinIO/S3 and Elasticsearch adapters (with `standalone` profile fallbacks), and formalize external marketplace client ports.
4. **Contract & Documentation Alignment:** Synchronize `contracts/openapi/` and `contracts/asyncapi/` with all implemented controllers and domain events, retire deprecated state machine usage, and clean up root-level review artifacts.

---

## Workstream 1: Bootstrap, Outbox & Persistence Alignment (Priority: Critical)

### 1.1 Unify Transactional Outbox Schemas & Sweeper
- **Problem:** `OutboxPollingRelay` (`catalog-context`), `DamOutboxPollingRelay`, and `LocalizationOutboxPollingRelay` update `status = 'PROCESSED', processed_at = ?`, whereas `OutboxReconciliationSweeper` (`pim-bootstrap`) queries `WHERE completed_at IS NULL AND created_at < NOW() - INTERVAL '60 SECONDS'` across only `catalog`, `compliance`, and `syndication` (skipping `dam` and `localization`, and using Postgres-only SQL that fails on H2).
- **Tasks:**
  - Add `completed_at`, `destination`, and `partition_key` columns to `dam.outbox_event` and `localization.outbox_event` in [`infra/db-init/03-lifecycle-resilience.sql`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/infra/db-init/03-lifecycle-resilience.sql) and [`schema-standalone.sql`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/backend-java/pim-bootstrap/src/main/resources/schema-standalone.sql).
  - Update `OutboxPollingRelay`, `DamOutboxPollingRelay`, and `LocalizationOutboxPollingRelay` to set `completed_at = processed_at` upon successful dispatch.
  - Refactor `OutboxReconciliationSweeper` to pass a Java `Timestamp.from(Instant.now().minusSeconds(60))` parameter (H2 + PostgreSQL compatible) and include `dam` and `localization` schemas.

### 1.2 Full-Context `@SpringBootTest` Smoke Test
- **Tasks:**
  - Add `PimApplicationContextTest` in `backend-java/pim-bootstrap/src/test/` verifying `PimApplication` starts cleanly under the `standalone` profile (`H2`) and that all `@Entity`, `@Repository`, `@Service`, and `@RestController` beans wire without conflicts.
  - Add a PostgreSQL Testcontainers integration test verifying `01-create-schemas.sql` + `02-enable-jsonb.sql` + `03-lifecycle-resilience.sql` pass `hibernate.ddl-auto: validate`.

### 1.3 Replace In-Memory Repositories in `compliance-context` & `taxonomy-context`
- **Tasks:**
  - `compliance-context`: Create `ComplianceReportJpaEntity` and `PostgresComplianceReportRepository` (mapping `compliance.compliance_report` in DDL), replacing [`InMemoryComplianceReportRepository.java`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/backend-java/compliance-context/src/main/java/com/retail/pim/compliance/infrastructure/persistence/InMemoryComplianceReportRepository.java) as `@Primary`.
  - `taxonomy-context`: Create `ComplianceRuleJpaEntity` and `PostgresComplianceRuleRepository` (mapping `taxonomy.compliance_rule` in DDL), replacing [`InMemoryComplianceRuleRepository.java`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/backend-java/taxonomy-context/src/main/java/com/retail/pim/taxonomy/infrastructure/persistence/InMemoryComplianceRuleRepository.java) as `@Primary`.

---

## Workstream 2: `dam-context`, `localization-context` & `taxonomy-context` Completion (Priority: High)

### 2.1 `dam-context` REST API, MinIO Adapter & Test Suite
- **Tasks:**
  - Create `DigitalAssetController` (`/api/v1/dam/assets`) supporting multipart/metadata upload, rendition status lookup, product linking (`POST /{id}/links`), and DRM license inspection.
  - Upgrade [`S3AssetStorageRepository.java`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/backend-java/dam-context/src/main/java/com/retail/pim/dam/infrastructure/aws/S3AssetStorageRepository.java) to support real S3/MinIO object operations (using AWS SDK v2 `S3Client` configured via `pim.dam.s3.endpoint`, with a `standalone` in-memory/noop implementation).
  - Add unit & MockMvc tests under `backend-java/dam-context/src/test/`:
    - `DigitalAssetTest` (upload, link, DRM expiration, 24h `AssetLicenseExpiringSoon` pre-warning).
    - `AssetLifecycleServiceTest` & `RenditionGenerationWorkerTest`.
    - `DigitalAssetControllerTest` (MockMvc).

### 2.2 `localization-context` REST API & Test Suite
- **Tasks:**
  - Create `RegionalCatalogController` (`/api/v1/localization/items`) supporting regional item lookup, applying attribute overrides (`POST /{productId}/regions/{regionCode}/overrides`), adding translation blocks, and registering/listing `RegionRule` configurations.
  - Add unit & MockMvc tests under `backend-java/localization-context/src/test/`:
    - `RegionalCatalogItemTest` & `RegionRuleRegistryTest` (dynamic region onboarding).
    - `UomConverterTest` (imperial $\leftrightarrow$ metric conversions).
    - `RegionalCatalogServiceTest` (non-destructive delta sync on re-publish).
    - `RegionalCatalogControllerTest` (MockMvc).

### 2.3 `taxonomy-context` Test Coverage
- **Tasks:**
  - Add `ClosureTableRepositoryImplTest` (subtree queries, cycle-detection on `moveCategory`, depth ordering) and `CategoryControllerTest` (MockMvc).

---

## Workstream 3: `catalog-context` Cleanup & AI-Ready HITL Boundary (Priority: Medium)

### 3.1 Consolidate Deprecated `ProductLifecycleState`
- **Problem:** `ProductFamily` currently carries both the `@Deprecated ProductLifecycleState` (used by `ProductEnrichmentController`) and `FamilyLifecycleState` + `VariantLifecycleState`.
- **Tasks:**
  - Align `ProductEnrichmentController` and `ProductLifecycleService` to synchronize `FamilyLifecycleState` transitions cleanly, and document/fence legacy `ProductLifecycleState` fields for removal once OpenAPI consumers migrate.

### 3.2 Prepare Java-Side HITL Review Queue Boundary (for future `ai-python`)
- **Tasks:**
  - Add `EnrichmentReviewItem` entity + `catalog.enrichment_review_queue` table + `EnrichmentReviewController` (`/api/v1/catalog/review-queue`) to accept low-confidence (`< 0.85`) enrichment payloads and allow approval/rejection into `ProductFamily` without writing `ai-python` yet.

---

## Workstream 4: `syndication-context` Real Edge Adapters & Docker Infra (Priority: Medium)

### 4.1 Complete `infra/docker-compose.yml`
- **Tasks:**
  - Add `redis` (`redis:7-alpine` on port `6379`) and `elasticsearch` (`elasticsearch:8.13.4` single-node dev config on port `9200`) services to [`infra/docker-compose.yml`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/infra/docker-compose.yml).

### 4.2 Replace In-Memory Edge Persistence in `syndication-context`
- **Tasks:**
  - Create `ChannelCatalogJpaEntity` and `PostgresChannelCatalogRepository` (table `syndication.channel_catalog`) to replace [`InMemoryChannelCatalogRepository.java`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/backend-java/syndication-context/src/main/java/com/retail/pim/syndication/infrastructure/database/InMemoryChannelCatalogRepository.java).
  - Add an Elasticsearch REST/Java Client implementation for `ElasticsearchProjectionRepository` (activated when `pim.syndication.elasticsearch.enabled=true`, keeping the `ConcurrentHashMap` adapter for `standalone` tests).
  - Introduce a `MarketplaceFeedClient` port in `syndication-context` implemented by `AmazonMarketplaceApiClient` (with configurable endpoint + retry/backoff hooks).

---

## Workstream 5: Contract Sync & Repository Hygiene (Priority: Medium)

### 5.1 Sync OpenAPI & AsyncAPI Contracts
- **Tasks:**
  - Update [`contracts/openapi/catalog-api.yaml`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/contracts/openapi/catalog-api.yaml) to match `/api/v1/catalog/products`, `/revisions`, `/holds`, `/financials`, and `/review-queue`.
  - Add OpenAPI specs for `compliance-api.yaml`, `dam-api.yaml`, `localization-api.yaml`, and `syndication-api.yaml`.
  - Update [`contracts/asyncapi/catalog-events.yaml`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/contracts/asyncapi/catalog-events.yaml) and add AsyncAPI specs for `compliance.report.events(.qos)`, `dam.asset.events`, `localization.regional.events`, and `syndication.channel.events`.

### 5.2 Documentation & Root Cleanup
- **Tasks:**
  - Move the 9 root-level draft/review markdown files (`critic_report.md`, `zoom_out_report.md`, `goldfish_review_report.md`, etc.) into `docs/reviews/`.
  - Update [`README.md`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/README.md) and [`docs/codebase-state-and-progress-audit.md`](file:///home/annguyen/master_projects/DDD-AiAgentFriendly-Capstone2/docs/codebase-state-and-progress-audit.md) to reflect all 8 Java modules (`compliance-context`, `pim-bootstrap`), updated `docker-compose.yml`, and current test counts.

---

## Execution Order & Verification Gates

| Order | Workstream | Verification Gate |
|---|---|---|
| **1** | Workstream 1 (Outbox, Bootstrap `@SpringBootTest`, Compliance/Taxonomy JPA) | `mvn test` passes + `PimApplicationContextTest` boots H2 & Postgres Testcontainers cleanly |
| **2** | Workstream 2 (DAM, Localization & Taxonomy REST APIs, MinIO, Tests) | `mvn test` passes with new tests in `dam-context`, `localization-context`, `taxonomy-context` |
| **3** | Workstream 3 (`catalog-context` FSM cleanup & HITL review-queue API) | `mvn test` + ArchUnit 14/14 rules pass |
| **4** | Workstream 4 (`docker-compose.yml` Redis/ES + Syndication JPA/ES adapters) | `docker compose config` valid; `mvn test` passes |
| **5** | Workstream 5 (OpenAPI/AsyncAPI sync, root cleanup, docs refresh) | All endpoints/events documented; clean repository root |
