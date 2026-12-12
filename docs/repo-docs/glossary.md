# Glossary

| Term | Plain meaning | Further reading |
| --- | --- | --- |
| ProductFamily | The core aggregate root grouping a product's shared attributes, lifecycle state, and variants (SKUs) | [One Real Run](walkthroughs/one-real-run.md) |
| Transactional Outbox | Pattern that persists domain events in the same database transaction as aggregate state so downstream contexts never miss updates | [Product Lifecycle & Outbox](modules/product-lifecycle.md) |
| PublishabilityGate | Domain service that validates whether a `ProductFamily` meets compliance and completeness rules before publishing | [Code Map](code-map.md) |
| Bounded Context | An explicit module boundary (`catalog-context`, `taxonomy-context`, `dam-context`, etc.) owning its own domain model and persistence | [Code Map](code-map.md) |
