# One Real Run: Creating and Enriching a Product

This walkthrough follows a single product family from initial draft creation to enrichment, showing how the REST adapter, application service, domain aggregate, and transactional outbox work together without leaking infrastructure concerns into the domain.

## Step 1: Receive the HTTP request at the presentation adapter

A merchandising portal or upstream integration sends a `POST` request to `/api/v1/catalog/products` with a product code, name, description, category ID, and initial attributes. [ProductEnrichmentController](../../../backend-java/catalog-context/src/main/java/com/retail/pim/catalog/presentation/ProductEnrichmentController.java#L35-L55) deserializes the JSON payload into `CreateDraftRequest` and delegates to `ProductLifecycleService`.

## Step 2: Enforce uniqueness and instantiate the domain aggregate

[ProductLifecycleService.createDraftProduct](../../../backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/ProductLifecycleService.java#L67-L85) wraps the use case in `executeWithRetry` to handle optimistic locking conflicts. It first checks `productRepository.existsByCode(command.code())` to prevent duplicate product codes, then calls `ProductFamily.createDraft(...)` to instantiate the aggregate root in the `DRAFT` lifecycle state.

## Step 3: Persist state and dispatch domain events atomically

Within the `@Transactional` boundary, `ProductLifecycleService` saves the `ProductFamily` via `ProductRepository` (implemented by `PostgresProductRepository`) and calls `dispatchDomainEvents(draftProduct)` to publish recorded domain events through `OutboxEventPublisher` and Spring's `ApplicationEventPublisher`.

## Step 4: Enrich the draft with localized copy and attributes

When marketing or AI enrichment adds localized descriptions and attributes, `ProductLifecycleService.enrichProduct` loads the aggregate by ID (throwing `ResourceNotFoundException` if missing), invokes `product.enrich(localizedDescriptions, attributes)` to transition from `DRAFT` to `ENRICHED`, saves the updated aggregate, and dispatches the resulting domain events.

## Verification Hook

To verify that architectural boundaries between presentation, application, domain, and infrastructure remain intact, run the ArchUnit suite in `backend-java/`:

```bash
cd backend-java && mvn test -Dtest=ArchUnitBoundaryTest
```

*(Note: Maven execution was blocked in the sandbox environment due to read-only `~/.m2/repository/.locks`; run in a writable local environment.)*

Evidence status: Confirmed unless noted.
