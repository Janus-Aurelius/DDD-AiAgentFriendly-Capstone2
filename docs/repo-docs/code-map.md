# Code Map

This map covers all in-scope first-party source directories in `backend-java/`, `contracts/`, and `infra/`.

**Exclusions:** `ai-python/` and `frontend/` are excluded because they contain only placeholder `README.md` files in Phase 1.

| Area | Responsibility | Key Files / Symbols | Connects To |
| --- | --- | --- | --- |
| `backend-java/shared-kernel` | Common DDD base classes (`AggregateRoot`, `DomainEvent`, `Entity`) and base exceptions | `com.retail.pim.shared.domain`, `com.retail.pim.shared.exceptions` | All bounded contexts |
| `backend-java/catalog-context` | Core PIM domain: `ProductFamily`, `Variant`, `PublishabilityGate`, lifecycle orchestration, outbox persistence | `ProductEnrichmentController`, `ProductLifecycleService`, `ProductFamily`, `PostgresProductRepository` | `shared-kernel`, `compliance-context`, downstream via outbox events |
| `backend-java/taxonomy-context` | Category tree classification using closure tables | `CategoryNode`, `ClosureTableRepositoryImpl`, `CategoryController` | `catalog-context` (by `categoryId`) |
| `backend-java/dam-context` | Digital Asset Management, renditions, license expiration events | `DigitalAsset`, `RenditionGenerationWorker`, `S3AssetStorageRepository` | `catalog-context` (`AssetLicenseExpiredListener`) |
| `backend-java/localization-context` | Regional catalog overrides and fan-out on product publish | `RegionalCatalogItem`, `RegionalCatalogService`, `GlobalProductPublishedListener` | `catalog-context` events |
| `backend-java/syndication-context` | CQRS read-model projections and marketplace syndication | `ChannelCatalog`, `ProductReadModelProjector`, `ElasticsearchProjectionRepository` | `catalog-context` events |
| `backend-java/compliance-context` | Category and UOM compliance validation policies | Compliance validators and policies | `catalog-context` |
| `backend-java/pim-bootstrap` | Spring Boot entrypoint, scheduled jobs, outbox sweeper, ArchUnit tests | `PimApplication`, `TemporalEmbargoScheduler`, `OutboxReconciliationSweeper`, `ArchUnitBoundaryTest` | All backend modules |
| `contracts/` | API-first OpenAPI and AsyncAPI specifications | `contracts/openapi/*.yaml`, `contracts/asyncapi/*.yaml` | `catalog-context`, `taxonomy-context` |
| `infra/` | Local Docker Compose and DB initialization scripts | `infra/docker-compose.yml`, `infra/db-init/` | `pim-bootstrap` |

For deeper mechanism details on product lifecycle and outbox guarantees, see [Product Lifecycle & Outbox](modules/product-lifecycle.md).

Evidence status: Confirmed unless noted.
