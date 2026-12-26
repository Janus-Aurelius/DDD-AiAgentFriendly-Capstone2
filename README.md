# DDD AI-Agent Friendly PIM Platform (Capstone 2)

An enterprise-grade Product Information Management (PIM) platform built with **Domain-Driven Design (DDD)**, **Hexagonal Architecture (Ports and Adapters)**, API-first contracts, and an autonomous AI agent enrichment workflow.

---

## 📁 Repository Structure

```
├── contracts/                            # API-FIRST DESIGN BOUNDARY
│   ├── openapi/
│   │   ├── catalog-api.yaml              # REST spec for Product CRUD, Revisions, Holds, Financials & Review Queue
│   │   ├── compliance-api.yaml           # REST spec for Compliance Reports & Emergency Recalls
│   │   ├── dam-api.yaml                  # REST spec for DAM Assets, Renditions & DRM Licenses
│   │   ├── localization-api.yaml         # REST spec for Regional Overrides, Translations & RegionRules
│   │   ├── syndication-api.yaml          # REST spec for Storefront Availability Readiness Gate
│   │   └── taxonomy-api.yaml             # REST spec for Category Trees
│   └── asyncapi/
│       ├── catalog-events.yaml           # Specs for ProductCreated, ProductEnriched, ProductPublished, Tombstoned
│       ├── compliance-events.yaml        # Specs for ComplianceEvaluated & QoS Emergency Recall events
│       ├── dam-events.yaml               # Specs for AssetUploaded, AssetLinked, DRM Expiration events
│       ├── localization-events.yaml      # Specs for RegionalItemPublished events
│       └── syndication-events.yaml       # Specs for EmbargoLifted events
│
├── backend-java/                         # MAVEN MULTI-MODULE (Phase 1 Core)
│   ├── pom.xml                           # Parent POM (Spring Boot 3.3.0, Java 17)
│   │
│   ├── shared-kernel/                    # COMMON DDD BUILDING BLOCKS
│   │   ├── pom.xml
│   │   └── src/main/java/com/retail/pim/shared/
│   │       ├── domain/                   # Base classes: AggregateRoot, DomainEvent, Entity
│   │       └── exceptions/               # Base DomainException, ResourceNotFoundException
│   │
│   ├── catalog-context/                  # CORE PIM DOMAIN (Hexagonal Architecture)
│   │   ├── pom.xml
│   │   └── src/main/java/com/retail/pim/catalog/
│   │       ├── domain/                   # PURE JAVA (No Spring, No DB annotations)
│   │       │   ├── model/ProductFamily.java        # The Aggregate Root
│   │       │   ├── model/ProductVariant.java       # Internal Entity (SKU)
│   │       │   ├── valueobjects/AttributeValue.java# Immutable attribute data
│   │       │   ├── valueobjects/Dimensions.java    # Standardized weight/size
│   │       │   └── repository/ProductRepository.java # Interface (The "Port")
│   │       │
│   │       ├── application/              # USE CASES (Orchestrates Domain & DB)
│   │       │   ├── commands/CreateProductCommand.java
│   │       │   ├── queries/GetProductDetailsQuery.java
│   │       │   └── services/ProductEnrichmentService.java
│   │       │
│   │       ├── infrastructure/           # ADAPTERS (Spring Data, Postgres, JSONB)
│   │       │   ├── persistence/PostgresProductRepositoryImpl.java # Implements the domain port
│   │       │   ├── persistence/entity/ProductJpaEntity.java       # JPA class mapping to tables
│   │       │   └── config/JsonbConverter.java                     # Maps ValueObjects to PG JSONB
│   │       │
│   │       └── presentation/             # WEB TIER
│   │           ├── rest/ProductController.java    # Implements openapi/catalog-api.yaml
│   │           └── mappers/ProductDtoMapper.java  # Converts Domain <-> DTO
│   │
│   ├── taxonomy-context/                 # CLASSIFICATION DOMAIN
│   │   ├── pom.xml
│   │   └── src/main/java/com/retail/pim/taxonomy/
│   │       ├── domain/model/CategoryNode.java
│   │       ├── infrastructure/persistence/ClosureTableRepositoryImpl.java
│   │       └── presentation/rest/CategoryController.java
│   │
│   ├── dam-context/                      # CONTEXT 4: DIGITAL ASSET MANAGEMENT
│   │   ├── pom.xml
│   │   └── src/main/java/com/retail/pim/dam/
│   │       ├── domain/model/DigitalAsset.java (Aggregate Root) & Rendition.java
│   │       ├── domain/events/AssetLicenseExpired.java (Wired to Core Catalog)
│   │       ├── application/services/RenditionGenerationWorker.java
│   │       └── infrastructure/aws/S3AssetStorageRepository.java
│   │
│   ├── localization-context/             # CONTEXT 5: LOCALIZATION & REGIONAL OPS
│   │   ├── pom.xml
│   │   └── src/main/java/com/retail/pim/localization/
│   │       ├── domain/model/RegionalCatalogItem.java (Aggregate Root) & RegionalOverride.java
│   │       ├── application/services/RegionalCatalogService.java
│   │       └── infrastructure/messaging/GlobalProductPublishedListener.java (Fans out US, CA, MX)
│   │
│   ├── syndication-context/              # CONTEXT 6: CHANNEL SYNDICATION (CQRS EDGE)
│   │   ├── pom.xml
│   │   └── src/main/java/com/retail/pim/syndication/
│   │       ├── domain/model/ChannelCatalog.java (Aggregate Root) & ChannelItemProjection.java
│   │       ├── application/projections/ProductReadModelProjector.java (The Great Aggregation)
│   │       ├── infrastructure/database/ElasticsearchProjectionRepository.java (<10ms queries)
│   │       └── infrastructure/external/AmazonMarketplaceApiClient.java (Amazon SP-API)
│   │
│   ├── compliance-context/               # CONTEXT 7: COMPLIANCE & GOVERNANCE ENGINE
│   │   └── src/main/java/com/retail/pim/compliance/
│   │
│   └── pim-bootstrap/                    # CENTRAL SPRING BOOT APPLICATION HARNESS
│       └── src/main/java/com/retail/pim/bootstrap/
│           ├── PimApplication.java
│           ├── schedulers/TemporalEmbargoScheduler.java
│           └── workers/OutboxReconciliationSweeper.java
│
├── ai-python/                            # (Empty in Phase 1 - Reserved for Phase 3)
│   └── README.md
│
├── frontend/                             # (Optional stub for Phase 6)
│   └── README.md
│
├── infra/                                # LOCAL DEVELOPMENT ENVIRONMENT
│   ├── docker-compose.yml                # Spins up PostgreSQL 16, pgAdmin 4, Kafka, MinIO, Redis, Elasticsearch
│   └── db-init/
│       ├── 01-create-schemas.sql         # Creates domain DB schemas
│       ├── 02-enable-jsonb.sql           # Postgres JSONB, Outbox & Closure Table DDL
│       ├── 03-lifecycle-resilience.sql   # Context outboxes, FSM states, review queue & temporal tables
│       └── 04-optional-commercial-observations.sql
│
└── docs/
    ├── context-map.md                    # Progressive-discovery knowledge & bounded-context map
    ├── cross-boundary-workflow.md        # Java meets Python AI blueprint
    ├── black-box-audit-report.md         # Fresh-eye architectural & code audit (latest)
    ├── technical-audit-report.md         # Technical audit against audit_scoped.md (latest)
    ├── codebase-state-and-progress-audit.md # Earlier state-of-codebase audit (historical)
    ├── enterprise-cross-domain-audit.md  # Earlier cross-domain audit (historical)
    ├── core-catalog-design-review.md     # Earlier Core Catalog review (historical)
    ├── cross-context-sync-and-review.md  # Earlier sync & review notes (historical)
    ├── designs/                          # Core vision, audit specs, TDD, tracker & AI concept docs
    ├── reviews/                          # Architecture review & critique reports
    ├── egm/                              # Brainstorm map & pre-hardening gap analysis
    ├── archive/                          # Archived design_draft.md for future AI brainstorming
    └── repo-docs/                        # Progressive codebase onboarding guide & glossary
```

---

## 🚀 Quick Start: Local Infrastructure

Start PostgreSQL 16 and pgAdmin:

```bash
cd infra
docker compose up -d postgres pgadmin
```

- **PostgreSQL**: `localhost:5432` (Database: `pim_db`, User: `pim_user`, Password: `pim_password`)
- **pgAdmin 4**: `http://localhost:5050` (Email: `admin@pim.local`, Password: `admin_password`)

The database automatically initializes the `catalog` and `taxonomy` schemas and required PostgreSQL extensions (`uuid-ossp`, `pgcrypto`, `btree_gin`).

### Isolated backend verification

Use JDK 17 and Maven 3.10.1 from a clean checkout of the repository. The executable module is `pim-bootstrap`. Its jar starts a loopback-only recovery runtime with `GET /health` and a database connectivity check. Full PIM context assembly is available to repository tests. The separate Catalog launcher exits before starting Spring. Compose starts PostgreSQL by default. The optional infrastructure services use the explicit `integrations` profile for isolated integration work.

```bash
mvn -f backend-java/pom.xml -B clean verify
docker compose -f infra/docker-compose.yml config --quiet
```

For a PostgreSQL startup check, provision a disposable PostgreSQL 16 database on loopback and apply `infra/db-init/01-create-schemas.sql`, `02-enable-jsonb.sql`, `03-lifecycle-resilience.sql`, and `04-optional-commercial-observations.sql` in that order. Set `DB_PORT`, `DB_NAME`, `DB_USER`, and `DB_PASSWORD` for the fixture database. The `prod` profile selects PostgreSQL.

```bash
DB_HOST=127.0.0.1 java -jar backend-java/pim-bootstrap/target/pim-bootstrap-1.0.0-SNAPSHOT.jar \
  --spring.profiles.active=prod --server.port=0 \
  --spring.datasource.hikari.connection-timeout=2000
```

Use the logged port to confirm `GET /health` returns `UP`. Repeat with `DB_NAME` set to a nonexistent database in the same fixture instance and expect startup to fail. The default `standalone` profile uses disposable H2. Schema validation and full business infrastructure checks run in the separate test fixtures.

The [PostgreSQL CI workflow](.github/workflows/postgresql.yml) runs the reactor with the `postgresql-it` Maven profile. For a local run, set `PIM_TEST_POSTGRES_URL` to the maintenance database JDBC URL on a disposable PostgreSQL 16 instance (for example, `jdbc:postgresql://127.0.0.1:55432/postgres`). Set `PIM_TEST_POSTGRES_USER=pim_user` to match the SQL grants and set `PIM_TEST_POSTGRES_PASSWORD` to the fixture password. The fixture account needs to create and drop databases and install the extensions in `infra/db-init`. The tests create and remove their own databases.

```bash
mvn -f backend-java/pom.xml -B -Ppostgresql-it clean verify
mvn -f backend-java/pom.xml -B -pl pim-bootstrap -am -Ppostgresql-it clean verify
```

---

## 🧩 Architectural Highlights

- **Pure Java Domain Model**: Core domain entities and value objects have **zero framework dependencies** (no Spring, no JPA annotations in `domain/`).
- **Hexagonal Architecture (Ports & Adapters)**:
  - Inbound: REST controllers translating HTTP requests to application commands/queries.
  - Outbound: Domain repository ports implemented by persistence adapters (`PostgresProductRepositoryImpl`, `ClosureTableRepositoryImpl`).
- **PostgreSQL JSONB + GIN Indexing**: Dynamic attributes are stored in JSONB columns with GIN indices for high search flexibility without schema migrations.
- **Closure Table Pattern**: The taxonomy category hierarchy uses a closure table (`category_closure`) allowing $O(1)$ subtree retrieval, efficient breadcrumb generation, and cycle-safe relocations.
- **Cross-Boundary AI Integration**: Read [`docs/cross-boundary-workflow.md`](./docs/cross-boundary-workflow.md) for the end-to-end design of Java event publishing and Python AI agent enrichment.
- **Knowledge Navigation**: Start with [`docs/context-map.md`](./docs/context-map.md) for the evidence-linked map of specs, audits, contracts, and bounded contexts, or [`docs/repo-docs/README.md`](./docs/repo-docs/README.md) for the Phase 1 code walkthrough and glossary.
