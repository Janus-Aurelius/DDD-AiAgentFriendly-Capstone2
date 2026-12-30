# OpenAPI availability in the recovery runtime

[Recovery readiness](recovery-api.yaml) is the packaged application's live HTTP contract. Its only business-independent route is loopback `GET /health`. The response describes database readiness and deliberately contains no product, permission, or integration information. Spring's `/error` mapping is framework plumbing.

The context specifications carry `x-pim-recovery-availability: gated`. Keep them as design and compatibility inputs until the owning task approves an adapter, authorization and a running contract test. The URLs in those files describe historical design endpoints.

| Specification | Main discrepancies and activation work |
| --- | --- |
| [Catalog](catalog-api.yaml) | The design's `/api/v1/products` family differs from the gated controller's `/api/v1/catalog/products`. SKU revisions are nested by SKU in the controller. Legacy family holds clear by reason and financial routes are nested by SKU. The review queue is a legacy flow. Use the governed commands for typed attributes, exact evidence and version-bound writes before exposing authoring, reviews or release discovery. |
| [Compliance](compliance-api.yaml) | Product reports and evaluation are declared under `/products/{productId}`. Source maps report lookup under `/reports/product/{productId}`, report identity under `/reports/{reportId}` and evaluation under `/evaluate/{productId}` beneath the compliance prefix. Recall remains gated. |
| [Taxonomy](taxonomy-api.yaml) | Category and rule path families appear in source. The legacy rule mutation lacks exact version enforcement. Immutable category schemas have a PIM command boundary and need separately approved schema discovery and DTO mapping. |
| [DAM](dam-api.yaml) | Asset upload, metadata, detail, rendition, link and license controllers remain gated. Asset and license recovery prerequisites apply before exposing them. |
| [Localization](localization-api.yaml) | Regional item, override, translation and rule controller paths remain gated. Locale authority and contribution rules require their downstream scope decision. |
| [Syndication](syndication-api.yaml) | The documented `/api/v1/syndication/storefront/availability/{sku}` differs from the gated bundle lookup `/api/v1/syndication/availability/bundles/{sku}`. Downstream projection and safe availability evidence still apply. |

The business DTO schemas and examples in these six files are unused by the packaged HTTP runtime. Internal command and PostgreSQL evidence does not certify an external payload. When a business adapter is proposed, pin exact resource IDs, version and idempotency semantics, typed values and units, and the allowed fields and error details. Test authentication and authorization, missing or withheld targets, stale and conflicting requests, and invalid data on the approved provider. Verify legacy client compatibility against agreed fixtures. Coordinate the transport and consumer checks with the AI integration lead before enabling agent access.
