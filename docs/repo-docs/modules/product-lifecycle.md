# Product Lifecycle & Outbox

`ProductLifecycleService` coordinates state transitions on `ProductFamily` (`DRAFT` -> `ENRICHED` -> `PUBLISHED`) while preserving transactional consistency between PostgreSQL state and downstream domain events.

## Why It Exists

Concurrent updates from merchandising UIs, supplier re-imports, and AI enrichment jobs can collide on the same `ProductFamily` row, and downstream contexts (`localization-context`, `syndication-context`) must never miss a published event if a broker is temporarily unavailable.

## Mechanism

1. **Optimistic-locking retry:** Every lifecycle method in [ProductLifecycleService](../../../backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/ProductLifecycleService.java#L41-L100) runs inside `executeWithRetry(...)`, retrying `OptimisticLockingFailureException` with exponential backoff.
2. **Domain-first state transition:** `ProductFamily` enforces invariants (such as unique product codes and required localized descriptions) before recording `DomainEvent` instances.
3. **Transactional outbox:** Within the same `@Transactional` boundary as `productRepository.save(...)`, `dispatchDomainEvents(...)` writes events via `OutboxEventPublisher` and publishes in-process Spring events.

## Representative Case: Duplicate Product Code

- **Input:** `CreateDraftProductCommand` with a `code` that already exists in `ProductRepository`.
- **Decision:** `productRepository.existsByCode(command.code())` returns `true` in `ProductLifecycleService.createDraftProduct`.
- **Outcome:** Throws `DomainException("Product with code '...' already exists")` before instantiating `ProductFamily` or writing to the outbox.

## Caveats

- `PublishabilityGate` is injected with `@Autowired(required = false)`, so standalone or partial test contexts must explicitly provide it when testing publishability rules.

Evidence status: Confirmed unless noted.
