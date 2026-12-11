# Source Evidence

## Scope and Coverage

This guide covers the Phase 1 Java backend (`backend-java/`) and its API/infrastructure boundaries (`contracts/`, `infra/`).

**Excluded from deep documentation:**
- `ai-python/` and `frontend/`: both directories currently contain only placeholder `README.md` files reserved for future phases.
- Root-level review/design markdown reports (`design_draft.md`, `critic_report.md`, etc.): design artifacts rather than runtime source.

## Traversal Log

| Pass | Target | Purpose | Key Finding |
| --- | --- | --- | --- |
| Pass 1 | [README.md](../../../README.md), `backend-java/` | Orient on repo structure, modules, and active code | `backend-java/` is a Spring Boot 3.3.0 / Java 17 Maven multi-module project with 8 modules (`shared-kernel`, `catalog-context`, `taxonomy-context`, `dam-context`, `localization-context`, `syndication-context`, `compliance-context`, `pim-bootstrap`). |
| Pass 1 | [ProductEnrichmentController.java](../../../backend-java/catalog-context/src/main/java/com/retail/pim/catalog/presentation/ProductEnrichmentController.java) | Trace the primary HTTP entrypoint | Exposes `/api/v1/catalog/products` endpoints for draft creation, enrichment, variant addition, and publishing, delegating to `ProductLifecycleService`. |
| Pass 2 | [ProductLifecycleService.java](../../../backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/ProductLifecycleService.java) | Verify transactional orchestration and outbox/event dispatch | Wraps lifecycle transitions in `executeWithRetry` (optimistic locking retry), enforces `PublishabilityGate` and `CategoryCompliancePolicy`, persists via `ProductRepository`, and dispatches domain events via `OutboxEventPublisher` and `ApplicationEventPublisher`. |
| Pass 2 | [ArchUnitBoundaryTest.java](../../../backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/architecture/ArchUnitBoundaryTest.java) | Verify architectural boundary enforcement | ArchUnit tests exist in `pim-bootstrap` to enforce hexagonal/DDD boundaries. |

## Falsifying Check

- **Claim checked:** `ai-python/` and `frontend/` are active services.
  - **Result:** Falsified by directory listing; both contain only `README.md` files.
- **Claim checked:** `mvn test -q` can run inside the default sandbox.
  - **Result:** Blocked in sandbox because Maven cannot acquire file locks in `~/.m2/repository/.locks` (read-only filesystem).

## Likely Reader Follow-Up

- How does `PublishabilityGate` decide whether a `ProductFamily` can transition to `PUBLISHED`?
- How does `OutboxEventPublisher` / `OutboxPollingRelay` guarantee reliable event delivery to downstream contexts (`localization-context`, `syndication-context`)?

## Evidence Audit Table

| Claim | Evidence | Confidence | Caveat | Used by |
| --- | --- | --- | --- | --- |
| `backend-java` is a Maven multi-module Spring Boot 3.3.0 / Java 17 project with 8 modules | `README.md`, `ls backend-java/` | Confirmed | None | `README.md`, `code-map.md` |
| `/api/v1/catalog/products` is the REST entrypoint for product lifecycle management | `ProductEnrichmentController.java#L35-L43` | Confirmed | None | `walkthroughs/one-real-run.md` |
| `ProductLifecycleService` orchestrates draft creation, enrichment, and publishing with optimistic-locking retry and outbox event dispatch | `ProductLifecycleService.java#L41-L100` | Confirmed | Full `publishProduct` method body beyond line 100 not read in this pass | `walkthroughs/one-real-run.md`, `modules/product-lifecycle.md` |
| `ai-python/` and `frontend/` are placeholder directories in Phase 1 | `ls ai-python/ frontend/` | Confirmed | Reserved for future phases | `README.md`, `code-map.md` |

Evidence status: Confirmed unless noted.
