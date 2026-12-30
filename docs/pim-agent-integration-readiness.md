# PIM and AI Agent integration readiness assessment

**Assessment date** 2026-12-13 UTC  
**Decision** **NO-GO — Major blockers must be resolved.**  
**Scope** Exact tracked snapshots of `phase1_DDD_PIM` and `feat/pim-read-only-sku` and their common Git ancestor. Recommendations are proposals. Evidence identifiers link to branch-pinned sources in §20.

## 1. Executive summary

The two branches can be reconciled in Git after **two Catalog persistence conflicts**. Both snapshots build in isolation with a local test-runtime adjustment. The SKU branch adds a feature-flagged read endpoint inside the PIM application. Its documented chat controller, model orchestration, tool executor and agent tests belong to a separate Spring AI project whose source was unavailable for this assessment. The branches alone cannot deliver an integrated PIM/chat application. [G1, G2, A1–A4, V1]

The main blockers are a reproducible agent build, authenticated and scoped PIM access, and reliable hold and restriction behavior on PostgreSQL. PIM recovery notes document lost edits on the same SKU and a missing suspension reason on PostgreSQL 16. Those runs predate this assessment and their original logs were unavailable here. The feature flag controls route registration. Existing catalog, review, recall and taxonomy routes have no application-level access policy in either inspected tree. Demo visibility rules also differ from the approved lifecycle design around scope and live working revisions. [P3, P5, P6, P12, A1, A2]

Keep PIM as the system of record. For the first integration, pair the existing PIM modular monolith with a thin, typed adapter in a separately runnable agent. Give the agent one exact-SKU read operation, a narrowly scoped optional taxonomy lookup and no access to PIM databases or command routes. Start with a synthetic-data reference run and gate real-data enablement on the release criteria in §§15–16.

The assessable dimensions earned **37.0 of 90 weighted points**, equivalent to **41.1/100 on assessed dimensions**. Assessment coverage is **90% by weight**. The full score remains bounded at **37–47/100** pending the unknown Agent Readiness dimension. Confidence is **high in the no-go decision at these commits**, moderate in the score, and limited for end-to-end behavior.

## 2. Branch inventory and current-state analysis

Evidence terms used below. **Verified** means directly inspected source, committed configuration or observed execution. **Documented** means a claim made by a repository document. **Inferred** means a consequence of the inspected design or code that needs further validation. **Unknown** means the evidence needed to decide was unavailable. An implemented path may still be partial for the business journey.

### 2.1 PIM branch at `e19e091f49d023f30c20bdbbb33259c11fa6ff81`

| Component | Purpose and status | Evidence |
|---|---|---|
| Build and bootstrap | Nine-project Maven reactor including parent. Java 17 source/target, Spring Boot 3.3.0, BOM-managed Spring Framework 6.1.8, Spring Kafka 3.2.0, Hibernate 6.5.2.Final, Jackson 2.17.1, PostgreSQL JDBC 42.7.3 and H2 2.2.224. Spring Boot scans the bounded contexts and enables scheduling. Surefire/Failsafe 3.5.5. | P1, P2, V1 |
| Catalog | Spring MVC controllers, use cases, repository ports, DDD family aggregate with SKU variants, JPA adapters. Draft, enrich, patch, approve, publish, reopen revision, add SKU, holds, working variant revisions, financial history, bundle dependencies, review and outbox paths are implemented in source. Publication, review and restriction guarantees remain partial at the system level. | P5–P8, P13–P16 |
| Taxonomy | Category tree, closure-table ancestors and descendants, moves, governance-rule CRUD subset. Cross-context references use UUIDs. Subtree movement/deletion and rule-version consistency require validation. | P9, P10, P20 |
| Compliance | Rule evaluation and persisted report paths, synchronous publish gate, emergency recall command and Kafka listener/publisher paths. Runtime acknowledgement, isolation and end-to-end recall ordering are unverified. | P6, P11, P17 |
| DAM | Asset upload, metadata, links, license and rendition paths. S3/MinIO HTTP adapter and background scans exist. Storage uses a local fallback without an endpoint. The external adapter needs production credential/signing verification. Metadata-only creation uses placeholder bytes and rendition generation simulates the transformed size. Partial. | P18 |
| Localization | Regional items, overrides, locale translations, UOM and region rules. Global publication listener exists. No model translator. The runtime rule registry is in-process, and rule composition and effective regional output need verification. Partial. | P19, P20 |
| Syndication | Bundle availability, channel projections and feedback, Redis mask, Elasticsearch adapter with in-process projection and an optional external write, and marketplace adapter with a configured endpoint. The Amazon adapter returns simulated success without a configured endpoint. Production marketplace and distributed read-model behavior are unverified. Partial. | P21 |
| Frontend and AI | `frontend/` and `ai-python/` each contain one README. Steward UI, agent UI and Python execution are planned. Supplier/Merchandising stand-alone contexts are absent in the Maven module list. | P1, P4 |
| Contracts and infrastructure | Six OpenAPI 3.0.3 files, five AsyncAPI 2.6 documents, Docker Compose for backing services, init SQL, and a PostgreSQL 16 CI service. Application is a Boot JAR. No app image, deployment manifest or verified production pipeline appears in the tree. Boot 3.3.x OSS support ended. See §12 for the production dependency gate. | P1–P3, P11, P22 |
| Testing and operational status | Unit, Mockito controller/service/adapter, ArchUnit, H2 context and opt-in real PostgreSQL schema/restoration/JSONB tests. Local reactor passed with the test-runtime adaptation in §20. Code coverage percentage, live CI result and production integration remain unknown. The committed race probe is separate from the default test patterns. | P22, V1 |

Spring DI composes the bounded contexts in one JVM. Catalog defines business-oriented repository and compliance ports. Compliance depends on Catalog and Taxonomy and supplies a publish-gate implementation. Syndication directly depends on Catalog. Spring transactions cover many use cases, while MVC reads, scheduled jobs, Kafka listeners and native JDBC coexist. This is a modular monolith with pragmatic coupling across contexts. [P1, P2, P6, P11, P21]

**Runtime and network inventory.** Bootstrap properties include `SERVER_PORT` (8080), `SPRING_PROFILES_ACTIVE` (defaults to `standalone`), `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASS`, `REDIS_HOST`, `REDIS_PORT`, `KAFKA_BOOTSTRAP_SERVERS`, and Spring Kafka settings. The PostgreSQL configuration uses Hibernate `validate`. Standalone creates/drops an in-memory H2 schema, disables Kafka listener autostart and excludes Redis auto-configuration. Compose lists PostgreSQL 16 (5432), Kafka 3.7.0 (9092), Redis 7 (6379), MinIO (9000/9001), Elasticsearch 8.13.4 (9200) and pgAdmin (5050). S3 endpoint and bucket, Elasticsearch enablement/endpoint/index, Amazon endpoint and outbox intervals have separate properties. No credential values appear in this report. The Compose ports, development defaults, unpinned images and local broker settings require environment-specific production replacement. [P2, P3, P11, P17–P22]

### 2.2 SKU branch at `4f807ecbcaaee8cca8a29c68249ac29472e5fe85`

| Aspect | Independently inspected state | Evidence |
|---|---|---|
| Business purpose | Serve one exact published SKU and support a Vietnamese-language product Q&A demo with optional Taxonomy breadcrumb. PIM-side lookup implemented. Chat workflow documented externally. | A1–A4 |
| Build and architecture | Same nine-project Java 17/Boot 3.3.0 Maven PIM reactor, Spring DI, JPA and Kafka. No separate agent module, executable Python, provider dependencies, agent lockfile, agent database or UI assets in the tree. No committed GitHub workflow directory. | G2, A4, A6 |
| Frontend/backend | Same legacy PIM MVC surface as §2.1, with a conditional `PublishedSkuController` and read-only `PublishedSkuQuery`. Existing Taxonomy API supplies category names and ancestors. The separately described Spring AI chat UI/runtime and session lifecycle are unknown. | A1, A2, A4, A5 |
| API, data and migrations | Adds one GET and OpenAPI operation, plus H2 demo fixture. SKU query uses the Catalog repository, variant and family models and snapshot JSONB. No PostgreSQL DDL changes and no agent schema migration. The overlap in persistence is discussed in §4. | G2, A1–A3, A5, A6 |
| Security | `pim.agent.read-enabled=true` opts in to route registration. Snapshot membership and current visibility checks constrain the record. No identity or scope enforcement is wired into this endpoint. Demo docs use loopback, with real-data deployment outside their scope. Agent authentication, tool containment and storage policies are unknown. | A1, A2, A4 |
| Infra, external dependencies and jobs | PIM infrastructure and scheduled/event components remain present. The SKU request path is synchronous and adds no broker, provider, worker or store. Demo lists a separate Ollama/OpenAI-compatible model setup and external test properties. Draft architecture claims Java 21 / Boot 4.0.6 / Spring AI 2.0.0-M8 for the separate project. These versions and provider behavior are documented only. | A4, A6, P20 |
| Validation | The PIM reactor passed with the local adjustment and one opt-in PostgreSQL test skipped. Demo docs claim nine model-backed scenarios, 19 separate-project tests, and historical HTTP runs on H2. Those agent results were not independently reproduced. See §20 for current local PIM-side check results. | A4, V1 |

## 3. Current architecture diagrams

### PIM branch

```mermaid
flowchart LR
    Client[HTTP client] --> MVC[Spring MVC controllers]
    subgraph PIM["One Spring Boot JVM"]
        MVC --> Catalog[Catalog domain and application services]
        MVC --> Taxonomy[Taxonomy and rules]
        MVC --> Other["Compliance, DAM, Localization, Syndication"]
        Catalog -->|Publishability port| Other
        Taxonomy -->|Rule data| Other
        Catalog --> JPA[JPA and JDBC adapters]
        Taxonomy --> JPA
        Other --> JPA
        Jobs["Schedulers, relays and reconciliation"] --> JPA
        Other <-->|Domain events| Broker[Kafka listeners and publishers]
        Jobs --> Broker
    end
    JPA --> DB["PostgreSQL schemas or standalone H2"]
    Broker <-->|Configured topics| Kafka[Kafka]
    Other --> Edges["S3/MinIO, Redis, optional search and marketplace adapters"]
```

### SKU branch

```mermaid
flowchart LR
    subgraph PIM["Verified PIM source in SKU branch"]
        Flag["Conditional GET published-skus"] --> Query[PublishedSkuQuery]
        Query --> Repo[Catalog repository and aggregate reconstitution]
        Repo --> DB["PostgreSQL or standalone H2"]
        Tax[Taxonomy current ancestry] --> DB
        Existing["Other PIM contexts, jobs and legacy MVC routes"] --> DB
        Existing --> Infra["Configured Kafka, Redis and external adapters"]
    end
    subgraph External["Separate project described in demo"]
        Client[Chat client] -.-> Agent["PimDemoController and read adapter"]
        Agent -.->|Extract SKU from question| LLM[Model provider]
    end
    Agent -.->|Documented GET| Flag
    Agent -.->|Documented breadcrumb request| Tax
    Fixture[Synthetic SQL fixture] --> DB
```

## 4. Git divergence and merge conflict report

| Ref | Commit | Relationship |
|---|---|---|
| Common ancestor | `81ac8724f04b7a5865a0dd1a1c5aab03749857a5` | Ignore AGENTS.md. Single best merge base. |
| PIM tip | `e19e091f49d023f30c20bdbbb33259c11fa6ff81` | Only PIM-side unique commit. |
| SKU feature | `f79375b853f47b34904a4798722995122b4cddcb` | Only SKU-side non-merge commit. |
| SKU tip | `4f807ecbcaaee8cca8a29c68249ac29472e5fe85` | Merge with parents `f79375b` and `81ac872`. The branch name in its commit message does not imply ancestry from the later PIM tip. |

**PIM delta, 26 paths.** 15 additions, 10 modifications and one deletion. Additions include one PostgreSQL workflow, five bootstrap test/helper/probe files and nine recovery documents. Changes span `.gitignore`, README, six Catalog files (`ProductFamily`, `Variant`, `JsonbConverters`, `PostgresProductRepository`, `ProductJpaEntity`, `VariantJpaEntity`), and two POMs. The old `PostgresSchemaValidationIntegrationTest.java` is deleted and replaced by a rewritten `PostgresSchemaValidationIT.java` and the shared test helper. Git reports add/delete with rename detection.

**SKU delta, seven paths.** Four additions (`PublishedSkuQuery.java`, `PublishedSkuController.java`, demo Markdown and H2 fixture) and three modifications (`ProductFamily.java`, `PostgresProductRepository.java`, `catalog-api.yaml`). No renames in either delta. [G2]

`git merge-tree --write-tree --messages phase1_DDD_PIM origin/feat/pim-read-only-sku` returned exit **1**, with synthetic tree `ad175d7e5cfb8fcc93c5a0030eda2f9532519a46`. Its objects were written to a temporary directory, with the repository object database used as a read-only alternate. Git found four conflict hunks in two files. [G2, V1]

| Classification | Scope | Finding and proposed resolution |
|---|---|---|
| **Critical — text and data** | `PostgresProductRepository.toDomain` | Two conflict hunks. SKU branch assembles variants with command-style setters, exact enum parsing and new timestamps. PIM restores more stored state directly and accepts legacy mask labels under validation. Use one hydration path with timestamp and restriction round trips, while retaining the SKU query. [P7, A3] |
| **High — text and domain** | `ProductFamily` constructors and restore | Two conflict hunks. Both avoid replaying `addVariant` during hydration, in different ways. Retain PIM's explicit restore entry point and verify that the add-SKU guard, duplicate checks and event-free restoration remain in force. [P7, A3] |
| **Critical — semantic** | Published read and PIM policy | The lookup's global deny rules, legacy `SKU_DRAFT` exception, and current category join require reconciliation with scoped audience rules, independent holds and working revision semantics. Approve a visibility truth table and prove it against restored PostgreSQL data. [P6–P9, A1] |
| **High — semantic** | Trusted ingress and current write surface | Enabling one GET leaves existing command routes in the same process. Gate the exposed read contract by identity, audience and egress, and deny command paths to the agent role. [P5, P12, A2] |
| **High — semantic** | Migration and old persisted data | No PostgreSQL DDL edited on either side. Converter and restoration changes can affect persisted payload acceptance. Docker-init SQL and the standalone fixture serve different databases. Prove old-row compatibility, explicit rejection/quarantine of malformed rows and an additive upgrade/rollback path. [P3, P8, P10, A4] |
| **Medium** | Test build, dependencies and configuration | PIM adds Surefire/Failsafe and CI while SKU adds a feature property and demo variables. No competing POM or lockfile edit, route collision or agent dependency manifest in these refs. Retain the CI lane, pick and record the build toolchain, and add contract tests for enabled/disabled route registration. [P1, P22, A2, A6] |
| **Low** | Docs and fixture | Demo assumes Windows local paths and points outside the repository. Keep synthetic cases, replace unverifiable references with immutable agent-source and test links once available. Keep fixtures out of deployed data initialization. [A4] |

No textual overlap in infrastructure, migrations, dependencies or advertised routes was found. Backward-compatibility risks are legacy JSONB interpretation, family/variant state changes and existing OpenAPI drift. The additive GET leaves legacy UUID mappings in place at source level. Existing public clients and deployed schema versions are unknown.

## 5. Functional capability matrix

Agent-side implementation means an artifact present in the SKU branch. References to the external demo are identified as documented.

| Capability | PIM Implementation | AI Agent Implementation | Gap | Integration Requirement | Priority | Evidence |
|---|---|---|---|---|---|---|
| Exact published SKU | Catalog lookup port and release snapshot | Conditional Java GET and product visibility query | Identity, release metadata, real DB validation | Retain and harden exact lookup | P0 | P7, A1–A3 |
| Search and Q&A | Legacy product list/detail, category ancestry | Exact query only. External SKU extraction and template replies documented | No agent executable or scoped corpus search | Pin agent runtime and typed reader | P0 for exact Q&A, P2 for search | P5, P9, A4 |
| Create, enrich, modify, publish | Commands, versioned entities and publish gate | Missing | No safe delegation, provenance or conditional proposal | Human-governed proposals, transactional decisions | P1 | P5–P7, P14 |
| Category and attributes | Tree, rules, typed values and draft patching | Category UUID on published DTO. No classifier or extractor | Attribute schema and supplier mapping | Versioned definitions and controlled taxonomy IDs | P2 | P8–P10, A1 |
| Copy and translation | Descriptions, regional overrides and translations | Published description read. Generation planned | Locale validation, review, source language/version | Separate validated proposals | P2 | P4, P14, P19, A1 |
| Quality, completeness and duplicates | Compliance reports, publish checks, exact key constraints | Missing | No scoped quality API, completeness report or fuzzy workflow | Deterministic rules and review candidates | P2 | P6, P10, P11 |
| Human review and lineage | Review queue, revision/financial history and events, partial | External approval mechanisms in draft docs only | Approval identity and exact proposal versions missing | PIM adjudication and linked audit | P1 | P13–P17, P20 |
| Bulk or recommendations | Internal bundle cascade and projections | Missing | No governed bulk jobs or recommendation feed | Controlled jobs, quotas and scoped reads after MVP | P2/P3 | P15, P21 |
| Visibility, holds and recall | Domain rules and async projection masks | Key checks in SKU query | Duplicate policy logic and different scope semantics | Reuse PIM eligibility authority across both read paths | P0 | P6, P12, P21, A1 |
| UI and operations | Placeholder UI. PIM Boot JAR and infra | External chat endpoint documented | No integrated UX/session, approved operations or deployment | Authenticated chat/API client and production deployment contract | P0/P1 | P3, P4, A4 |

Complementarity lies in joining authoritative Catalog data to typed agent access. The two restoration implementations, and some publication/eligibility policies, overlap. The agent's draft approval workflow and PIM's current confidence-driven review would create competing decision paths if both could apply changes. Retain PIM domain, adapters, supported contracts and verification lane. Retain SKU query, contract, visibility cases and fixture as regression inputs. Supersede the duplicate restoration path. Consider removing demo-only shortcuts and obsolete contract entries only after compatibility and deprecation decisions.

## 6. Technical gap analysis

| Dimension | Compatibility and gap | Integration implication |
|---|---|---|
| Runtime and lifecycle | The inspected branches target the same Java 17/Boot 3.3 runtime. The separately described agent may use Java 21/Boot 4 and milestone Spring AI. That stack cannot safely be assumed to fit one Maven dependency graph or Spring context. PIM submodule wiring and component scans already have context dependencies. | Keep separate build and process boundaries. Share a versioned HTTP schema and test vectors. Manage independent startup, readiness, shutdown and upgrades. [P1, P2, P20, A6] |
| Synchronous and asynchronous work | Exact SKU can be request/response. Domain publish, recall, DAM and localization also have event and scheduling paths. Catalog marks event rows processed after initiating the Kafka send. Sweeper also calls send without awaiting acknowledgement and selects overdue rows without an exclusive claim. Its same-instance completion call needs transaction-proxy review. | Preserve a synchronous authoritative read. Stabilize acknowledgement, topic mapping, idempotency, retry/quarantine and ordering before event-triggered writes or bulk. [P11, P17] |
| Module boundaries | Existing Catalog ports and facades offer extension points. Current query duplicates policy checks alongside publication, syndication and recall paths. | Put visibility policy and status mapping under PIM ownership. Ensure projections and caches cannot override restrictions. [P6, P12, P21, A1] |
| Data consistency | JPA parent `@Version`, full aggregate merge, lazy children without their own version, optional hold version and native child updates create different conflict behavior. Variant suspension reloads after mutating a mapped object. The recovery tracker documents two PostgreSQL 16.14 probe runs with a same-SKU edit overwritten and a suspension reason missing after reload. Disjoint SKU writes survived and parallel family holds hit an optimistic conflict. The original logs were unavailable, and current interleavings and representative load remain unverified. | Require independent-transaction tests, release/current-mask consistency, and expected-version plus idempotency on writes. Benchmark large families. [P7–P8, P12, P15, P22–P23] |
| Frontend and UX | Both frontend trees are stubs. There is no observable framework, client routing, design system, shared components or state/session mechanism to reconcile. PIM review API stores status and notes, while external chat/approval UX remains unavailable. | First use an authenticated client or a minimal chat surface. Add an authoritative PIM review experience after version-bound review decisions exist. [P4, P13–P14, A4] |
| Infra and deployment | Local Compose and a PIM database CI lane exist. No pinned production process/image manifest, TLS/ingress trust policy, release promotion, rollback automation or SLO evidence was found. Redis/Elasticsearch and in-process projections may have different behavior across replicas. | Private PIM network, separately deployed adapter, scoped workloads, managed secrets, tracing and tested rollback. Avoid adding a broker, vector DB or API gateway solely for the read MVP. [P2–P3, P17, P21–P23] |

## 7. Integration use-case matrix

Complexity assumes the foundation in §§9 and 15 exists. Viability is a proposal. Existing agent capabilities beyond the checked-in Java query remain documented or unknown.

| Use case | Required PIM capability and interface | Existing AI/SKU state | Transform and rules | Access, failure/recovery | Complexity and feasibility |
|---|---|---|---|---|---|
| Product search and retrieval | Published-SKU GET now. Future scoped search with bounded cursor and visible fields | Exact GET implemented. General search missing | Canonical SKU and optional market/channel, stable cursor if search added | `pim:published:read`. Filter before pagination. Retry transient read within budget | S high for exact lookup. L moderate for search |
| Product Q&A | Published fields, optional category ancestry | SKU extraction, deterministic responses and degraded Taxonomy documented | Validate one SKU against original prompt. Keep catalog facts out of extraction prompts. Render evidence/status | Read scope and egress allowlist. Handle ambiguity, unavailable upstream and partial breadcrumb | M high for bounded Q&A |
| Create and modify | Draft creation and patching. Governed proposal interface required | No verified tools | Typed draft/patch, expected content and schema version, field allowlist | `pim:proposal:submit` and separate steward decision. Dedupe replay, reject stale | L moderate after write gates |
| Attribute extraction and enrichment | Typed `AttributeValue`, review, attribute schema and intake source | Planned in README. No extractor in branch | Untrusted source to typed fields, units, provenance, confidence | Proposal scope. Isolate bad input and route uncertain or invalid fields to review | L moderate |
| Automated descriptions | Snapshot copy plus reviewed working description | Published text only as data. Copy generation planned | Approved facts, locale and length limits, source/release ID | Proposal scope, human acceptance. Keep current release until publish | M moderate |
| Categorization and classification | Current category tree and governed move/assignment | Read category ID. No classifier | Candidate IDs, ranked evidence, taxonomy version, reject deleted nodes | Taxonomy read plus proposal. Refresh stale candidates | M moderate |
| Data quality validation | Compliance reports and publish checks | No verified validator tool | Deterministic rules and reason codes with advisory interpretation | Read/validate scoped to actor. Missing evaluation is indeterminate | M moderate |
| Missing attribute detection | Category-level versioned attribute definitions and existing typed values | Missing | Distinguish missing, invalid, optional and unknown. No invented values | Draft-read delegated permission if needed. Refresh schema on mismatch | M moderate after taxonomy schema work |
| Duplicate product detection | SKU/code uniqueness plus normalized IDs and scoped candidate search | Missing | Compare GTIN, source identity and normalized names. Separate candidate from confirmed duplicate | Scoped quality read. Escalate ambiguous matches to steward | L moderate, defer auto-merge |
| Translation and localization | Localized descriptions, regional overrides, allowed locale and units | No verified translator | Versioned source text, locale, unit policy and locked regulated fields | Separate proposal scope. Re-translate stale text and preserve approved version | M moderate |
| Bulk processing | Governed job API, limits, idempotent item operations, resumable status | Missing. Existing bundle cascade is an internal operation | Versioned batch manifest, per-item result, bounded queues | Dedicated bulk role and approval. Resume partial results with dedupe | XL low for first release |
| Product recommendations | Authorized search or curated relationship data | Missing | Release and audience filters, grounded candidate rationale | Read scope, bounded results and explicit missing evidence | L moderate once search exists |
| Human approval workflow | PIM review queue and revision commands, plus independently attributable version-bound decisions | External approval concepts documented. No in-tree flow | Exact proposal hash, actor and policy versions | Separate `pim:proposal:decide`. Re-review after content or policy drift | L moderate |
| Audit and traceability | Review, revision and financial history plus append-only command and release audit | External memory/trace details unverified | Correlation IDs tie principal, proposal, decision, event and release | Separate audit read, redaction and retention. Reconcile missing entries | L moderate |

The interfaces referenced above are the controller inventory in §8 and the proposed tool contracts in §9. Existing PIM controllers establish available application behavior. A new delegation contract is needed for agents to access governed drafts or propose changes. [P5–P6, P9–P11, P13–P21, A1–A4]

## 8. API and data contract assessment

### Runtime endpoint inventory

Base paths below refer to controller mappings in both snapshots, with the SKU-specific addition indicated separately. Controller response records and service logic are the implementation evidence.

| Base path | Operations and contract |
|---|---|
| `/api/v1/catalog/products` | GET list (`page=0`, `size=20`, optional status) and `/{id}` detail, POST `/draft`, `/{id}/enrich`, `/approve`, `/publish`, `/revision`, `/variants` under product ID, PATCH `/{id}/attributes`. JSON and UUID-family identifiers. [P5] |
| `/api/v1/catalog/families/{id}/holds` and `/api/v1/catalog/variants/{sku}/revisions` | GET/POST holds, DELETE `/{reason}`. Revision create, get/update by revision ID, submit and promote. Hold commands accept an optional version. [P12, P13] |
| `/api/v1/catalog/skus/{sku}/financials` and `/api/v1/catalog/review-queue` | Financial GET/PUT/POST with UOM and effective-time data. Review submit, status-filtered list and approve/reject. [P13, P14] |
| `/api/v1/categories` and `/api/v1/governance/rules` | Categories list/create/get, ancestors/descendants/tree, move and delete. Rule list/get/create/delete. [P9] |
| `/api/v1/compliance` | GET `/reports/product/{productId}`, `/reports/{reportId}`, POST `/evaluate/{productId}` and `/recalls`. [P11] |
| `/api/v1/dam/assets` | Multipart create, JSON metadata create, asset/rendition/license retrieval, link command. [P18] |
| `/api/v1/localization/items` | Product/region retrieval, post regional overrides and translations, get/post rules. [P19] |
| `/api/v1/syndication/availability/bundles/{sku}` | GET bundle availability. [P21] |
| `/api/v1/catalog/published-skus?sku=…` | SKU branch only. Conditional GET. Single exact string, nonblank and at most 100 Java string units. Published response has `status,sku,productId,name,description,categoryId`. Missing physical match gives 404. A known withheld SKU gives 200 with `NOT_PUBLISHED` and null product fields. Missing/invalid input gives 400. [A1, A2, A5] |

**Contract gaps.** Spring MVC with Jackson is the checked-in HTTP surface. No GraphQL, gRPC, webhook implementation or uniform problem schema for the inspected agent integration is present. Legacy listing uses offset-style pages and plain lists. The one-SKU API needs no pagination. There is no explicit rate limiting or consistent mutation-idempotency contract. Generic Spring error behavior and empty SKU error bodies require a deliberate versioned mapping. Legacy OpenAPI Catalog advertises `/api/v1/products`, Compliance report routes are ordered differently, and Syndication advertises a different availability path. Add producer/consumer verification before generating clients. Match nullability, input form and error semantics explicitly. For search, define stable ordering, bounded page size and per-actor quotas. [P5, P11, P16, P21, A5]

**SKU semantics.** The backing JPQL is exact equality and the controller passes the input unchanged. The variant constructor uppercases and trims stored SKU values, so the chosen boundary needs documented case, whitespace and encoding semantics, including literal plus signs. The query uses snapshot name/description, current category UUID, snapshot membership and current holds/masks. It rejects every nonempty market mask and any channel status other than active, independent of requested audience. It allows legacy draft SKU state with snapshot membership and other eligibility checks. A working family revision can change lifecycle state while a release snapshot remains. The approved CUJ expects the live view to continue serving eligible published content. Define explicit release eligibility and freeze contract tests for both cases. Include release version, taxonomy currency and a source timestamp. [P6–P9, A1, A3]

### Storage and ownership

| Schema/data | Model and relationship | Integration implication |
|---|---|---|
| Catalog families and variants | UUID PKs, unique family code and SKU, variant FK to family with cascade, family version and JSONB attributes/snapshot. Variant restrictions, holds, dates and metadata persisted. `category_id` is a logical UUID reference in the Catalog DDL. | PIM owns IDs, release, typed attributes and visibility. Never derive identity from model text beyond a validated lookup key. Avoid releasing internal financial or draft fields. |
| Revisions, bundles, review, financial | Variant working revisions reference variants. Bundle edges pair bundle variant and component SKU. Review references product and optional SKU. Financial history has valid/system time fields. | Use explicit command/decision records and stable evidence refs. Treat proposal/version data and published data as distinct views. |
| Taxonomy and Compliance | Taxonomy adjacency plus ancestor/descendant closure, unique codes and persisted rule definitions. Compliance reports relate logically to product versions/scope. | Verify category lineage and referential edge cases. Key rule decisions to the taxonomy/rule versions used. |
| DAM, Localization and Syndication | Asset metadata/rights, localized item reference keyed by global product and region, and edge projections. Outboxes span bounded contexts. | Keep locale/region and channel ownership in their context. Redis/cache/projections are derived. They need explicit revocation and rebuild semantics. |
| Bootstrap and migration | PostgreSQL init scripts 01–03 create schemas/base and add lifecycle/resilience fields. Separate H2 schema and synthetic fixture exist. No Flyway/Liquibase workflow in either tree. | Record migration baseline and append forward-compatible upgrades. Run against empty plus representative restored databases. Plan restore and revision compatibility before a rollout. |

The two branches use the same database engine and ORM for PIM. PostgreSQL reads under default Read Committed can see different committed states across queries, relevant to full-family hydration and a subsequent taxonomy request. Define the release/restriction visibility point, constrain content and policy to one authoritative snapshot where required, and explicitly allow best-effort current taxonomy. Preserve legacy masks and timestamps. Measure family graph load and avoid an unrestricted product index in the agent. [P7–P10, P15, P19, P21, A1, A3] [PostgreSQL 16 transaction isolation](https://www.postgresql.org/docs/16/transaction-iso.html)

## 9. Security, governance and agent readiness

### Agent inspection

| Topic | Evidence and status |
|---|---|
| Architecture and orchestration | Verified Spring MVC lookup inside PIM. External `PimDemoController`, `PimCatalogToolExecutorTest`, one extraction step, prompt membership validation and deterministic answer construction appear in docs. There is no executable agent, provider client, prompt file or run graph in either ref. |
| Provider abstraction and structured output | OpenAI-compatible/Ollama configuration and Gemini trial are documented. Abstract provider behavior, structured parsing/schema validation and tool registry enforcement are unknown. DTO and request validation in PIM are inspectable. |
| Context, memory and RAG | Demo documents product fields staying out of the model prompt. Concept docs discuss external state and memory. Source, retention, prompt windows, RAG, embeddings, vector DB and retrieval indexing are unverified. The exact Java query is the only verified agent-facing retrieval in scope. |
| Hallucination and content handling | Snapshot-only name/description and deterministic rendering are compatible with minimizing invented facts. Source enforcement of extraction and presentation isolation in the agent is unknown. Missing answer fields must surface as unknown. |
| Resilience and cost | The demo documents absent SKU, upstream failure and degraded taxonomy behavior. Retry, deadline, model limits, token count, quotas, provider failover and operational cost are unknown. Start with one bounded extraction call at most, a direct path for unambiguous SKU input and bounded PIM reads. Measure token counts, latency, concurrency, failures and cost per answered query. |
| Observability and evaluation | External test claims are documented. No in-tree agent telemetry, evaluation dataset, run audit, redaction or runtime test framework. The PIM-side fixture and ordinary tests are available and were exercised locally. | 

Evidence for this table is A1–A4, P20 and V1. Agent runtime review needs its pinned repository commit, dependency graph, threat model, traces and reproducible tests.

### Access and data governance

- **Identity and least privilege.** No security starter, auth filter chain, method guards or tenant scope enforcement was found in the inspected PIM sources. Deployment ingress is unknown. Use authenticated user sessions at the client boundary and audience-bound workload identity on private PIM requests. PIM must authorize the actor, operation, audience and resource scope. Where per-user access applies, carry signed delegated identity and intersect it with the agent's grants. Never grant a database credential or bundle draft, write, bulk or destructive tools into the read agent's role. [P2, P5, P12–P14, A2] [OWASP API Security Top 10](https://api-security.owasp.org/editions/2023/en/0x11-t10/)
- **Existing business rule bypass risks.** This branch's GET calls a read-only query. External agent write access cannot be inferred. If reachable, existing PIM command routes are a separate authority surface. `EnrichmentReviewItem.submit` can auto-approve at caller-provided confidence ≥0.85 and `EnrichmentReviewService` applies the proposal in that transaction. Review approvals currently lack a committed human principal/version-bound approval in the request/service path. Scope agent access to approved read routes. For writes, require independently authenticated human approval, provenance, version, an allowlist of editable fields and atomic audit. Wall off publishing, overrides, financials, recalls, category deletion and destructive operations. [P5, P11–P14]
- **Disclosure and isolation.** Distinct absent/withheld statuses reveal existence to callers able to observe the endpoint. Select who may know that distinction. Use a uniform unavailable representation for audiences without that permission and keep internal discrimination in protected audit. Redact identifiers and search terms in logs according to approved data classification. Declare single-tenant operation or enforce tenant scope end to end before serving multiple tenants. Allow only approved model egress and data fields, with per-audience quotas and private transport. [A1, A2, A5]
- **Untrusted content.** Treat prompts, product fields, supplier input and retrieved documents as data. Keep catalog content outside first-phase model prompts, validate exact extracted SKU and response schema, render content safely and allow tool calls only through application-owned definitions. Use a fixed upstream base URL, fixed credential audiences, size/time limits, no model-selected destination and explicit denial of unregistered tools. Validate model outputs as untrusted proposals. [A4] [OWASP GenAI Security Project guidance on excessive agency](https://genai.owasp.org/llmrisk/llm062025-excessive-agency/?lang=us)
- **Audit and secret handling.** Pass a request/correlation identifier through agent and PIM. Audit actor, workload, operation, decision, policy/release versions, timing and result class. For proposed edits retain a governed diff, reviewer, reason and event correlation. Approve retention and access rules for logs, user prompts, provider data, attachments and backups. Define deletion windows and restricted audit retention separately. Inject secrets from the deployment environment, rotate credentials, prohibit debug traces of raw prompts or tokens, and verify service boundary egress and TLS. [P3, P14, P17, A4]

### Proposed tool contracts

The tool schemas below specify required fields unless marked optional. Server-side identity, catalog audience and trace context come from authenticated execution context. Use a typed result envelope with `result`, optional `data`, and `requestId`. Controlled error classes include `INVALID_INPUT`, `UNAUTHENTICATED`, `FORBIDDEN`, `UNAVAILABLE`, `RATE_LIMITED`, `UPSTREAM_UNAVAILABLE`, `CONFLICT` and `VALIDATION_FAILED`. Retry read failures within the request budget. For proposals, return the original receipt for identical replays and conflict on mismatched payload reuse. Keep internal reason details out of client/provider payloads where disallowed.

| Tool | Purpose and input schema | Output schema | Permissions and validation | Side effects, error and approval |
|---|---|---|---|---|
| `get_published_sku` | Exact lookup `{sku:string[1..100], market?:string, channel?:string}` | `{sku, visibility, productId?:uuid, name?:string, description?:string, categoryId?:uuid, releaseVersion?:string, asOf?:date-time}` | `pim:published:read`. One key, documented canonicalization, approved audience. In MVP market/channel derived or validated against one approved audience | Read and audit. Unavailable distinction as authorized. No human approval |
| `get_category_breadcrumb` | Resolve current category from an allowed release `{productId:uuid, releaseVersion:string, categoryId:uuid}` | `{categoryId, ancestors:{id:uuid,name:string}[], taxonomyVersion?:string, asOf:date-time}` | `pim:published:read`. Category must derive from an authorized SKU response. PIM verifies visibility and bounds ancestry | Read and audit. Optional result on category timeout/missing. No human approval. Can be internal to the read facade |
| `search_published_products` | Future bounded search `{query:string, limit:int[1..50], cursor?:string}` | `{items:{sku,name,releaseVersion}[], nextCursor?:string}` | Separate scoped search grant. Bound query, filters and page cursor to audience | Read and audit. Apply quotas and reject invalid cursor. No approval |
| `validate_product_data` | Future advisory check `{productId:uuid, revisionVersion:string, checks:string[]}` | `{policyVersion:string, findings:{code,field,severity}[]}` | `pim:quality:read` plus allowed draft scope. Bounded allowlisted checks and pinned schema | Read-only compute and audit. Return indeterminate when policy/data is missing. No approval |
| `submit_product_proposal` | Draft creation or edit proposal `{kind:enum, targetId?:uuid, expectedRevision?:string, schemaVersion:string, changes:object, evidenceRefs:string[], idempotencyKey:string}` | `{proposalId:uuid, status:enum, proposalVersion:string, validationIssues:object[]}` | `pim:proposal:submit`. Conditional target/version by kind, per-field types, units, locale, evidence and size. Forbid protected facts | Creates a proposal and audit only. 409 stale or idempotency mismatch. Human decision required before canonical change |
| `get_proposal_status` | Retrieve scoped current status `{proposalId:uuid}` | `{state:enum, proposalVersion:string, reasonCode?:string, updatedAt:date-time}` | `pim:proposal:read`. Author/delegation or steward visibility | Read and audit. No approval required. Approve/reject through steward UI/API, outside the agent toolset |
| `submit_bulk_proposal_job` | Future governed batch `{manifestId:uuid, schemaVersion:string, idempotencyKey:string}` | `{jobId:uuid, state:enum, itemCount:int}` | Dedicated bulk grant, manifest version/ownership, field and volume caps | Queues approved validation work. Separate human batch and item decision policy. Resume idempotently. Destructive actions excluded |

Implementation order is one lookup, then optional breadcrumb inside the same typed adapter. Add a gateway when shared ingress requirements justify it. An MCP server is viable if multiple clients need a standard tool surface and a separately supported authentication model. Event-driven delivery is appropriate for durable asynchronous proposals after outbox remediation. Direct database integration would bypass PIM policy and bind the agent to the aggregate/storage format.

## 10. Integration architecture decision matrix

Proposal-specific rubric. **5** is most favorable, including lower effort, complexity or regression risk. Weights are assessor-selected for a secure, incremental read-first release. Scores sum as `weight × rating ÷ 5`. This matrix compares designs and is independent of current readiness.

| Criterion | Weight | A. Direct merge | B. In-process modular monolith | C. Independent services | D. Typed adapter on private REST |
|---|---:|---:|---:|---:|---:|
| Technical feasibility and codebase fit | 12% | 2 | 3 | 4 | 4 |
| Implementation effort | 9% | 2 | 2 | 3 | 4 |
| Architectural simplicity | 8% | 2 | 3 | 2 | 4 |
| Security and containment | 15% | 1 | 3 | 4 | 5 |
| Maintainability | 10% | 2 | 4 | 4 | 4 |
| Scalability | 7% | 2 | 3 | 5 | 4 |
| Performance | 6% | 4 | 5 | 3 | 4 |
| Deployment simplicity | 7% | 3 | 4 | 2 | 4 |
| Testing simplicity | 7% | 2 | 3 | 3 | 4 |
| Regression risk | 8% | 1 | 3 | 4 | 5 |
| Extensibility | 6% | 2 | 3 | 5 | 4 |
| Reversibility | 5% | 2 | 3 | 4 | 5 |
| **Weighted result** | **100%** | **39.2** | **64.0** | **72.2** | **85.6** |

| Option | Rationale and trade-offs |
|---|---|
| A — Direct merge | Reconciles Java source and runs one PIM build, but the agent is absent from the refs. Bringing an external runtime into the same app would add dependency convergence, authority and broad regression work. Possible in-process speed does little for skewed model latency and does not restore data contracts. |
| B — Modular monolith | A deterministic in-process feature can be maintainable through an explicit Catalog port, efficient and simple to deploy. Hosting the described external model stack in the same runtime would require compatibility proof, rate isolation and a boundary that prevents internal command or repository access. |
| C — Service-based integration | Private HTTP and future events permit independent toolchains and scaling. A broad service program adds service discovery, broker semantics, compatibility and cross-service observability before the read case requires them. |
| D — Controlled adapter on private REST | Retains the existing PIM modular monolith and a separately runnable agent with one typed interface. Fits the checked-in GET and isolates credentials, deploys and failures. Adds a network hop and two contracts to operate. Limited exposure and feature rollback are explicit. Feasibility depends on obtaining the external agent and proving the read policy. |

Option D is a focused combination of B's PIM boundaries and C's independent runtime. Current REST, DDD seams and absence of an in-tree agent support that choice. If the separate runtime cannot be brought under reproducible build and review, reassess a deterministic, separately runnable reference adapter with the owner. Revisit service split, MCP or gateway only against defined product requirements.

## 11. Recommended target architecture

```mermaid
flowchart LR
    User[Authorized user] -->|Session and request| Chat
    subgraph Consumer["Application boundary"]
        Chat[Authenticated chat endpoint]
        Extract[Validate one SKU and bind audience]
        Tools[Typed PIM read adapter]
        Render[Deterministic answer and provenance]
        Chat --> Extract --> Tools
        Tools --> Render --> Chat
    end
    subgraph Provider["Restricted external provider boundary"]
        Model[Optional SKU extraction model]
    end
    Extract -->|Minimized question when needed| Model
    Model -->|Candidate string as untrusted data| Extract
    subgraph PimBoundary["Private authoritative PIM boundary"]
        Read[Authenticated scoped read façade]
        Vis[Release and current eligibility checks]
        Tax[Allowed current taxonomy ancestry]
        Store[PostgreSQL PIM schemas]
        Read --> Vis --> Store
        Read --> Tax --> Store
        Commands["Existing command routes with separate policy"]
        Steward["Future steward review interface"]
        Steward -->|Version-bound human decision| Commands --> Store
    end
    Tools -->|Read-only workload and delegated scope| Read
    Read -->|Typed release fields and allowed category data| Tools
    Chat --> Audit[Redacted trace and policy audit]
    Read --> Audit
    Commands --> Audit
```

The application provides one user workflow with independent PIM and agent runtime lifecycles. PIM owns release and restriction truth and independently checks all writes. The agent consumes only the approved view. Future changes enter through a versioned proposal interface with a steward decision path. Deploy the read contract disabled initially and maintain a kill switch for both route and agent tool registration.

## 12. Integration readiness scorecard

Scale follows the requested 0–5 rubric. The rating describes these pinned branches. Each score uses evidence about an observable dimension. Agent runtime absence is recorded separately as unknown.

| Assessment dimension | Weight | Rating | Weighted points | Justification |
|---|---:|---:|---:|---|
| Architecture compatibility | 15% | 3 | 9.0 | Java PIM module composition and an additive REST seam support a separately hosted adapter with moderate boundary work. The independent runtime fit stays conditional. [P1, P2, A1–A4] |
| Git and code compatibility | 10% | 2 | 4.0 | Two merge conflicts touch aggregate/variant reconstitution, a broad business dependency despite the small file count. No conflicting POM or DDL files. [G2, P7, A3] |
| API and integration contracts | 15% | 2 | 6.0 | Validated H2 SKU contract and taxonomy routes exist. Scope, visibility/versioning, error contract, legacy spec drift and external consumer verification require remediation. [P9, P16, A1, A2, A5, V1] |
| Database and data compatibility | 15% | 2 | 6.0 | Common engine and ORM. PIM docs report seven prior PostgreSQL checks plus a separate probe that reproduced lost writes and a missing hold reason. The combined shape, visibility and upgrade behavior still need verification. [P7–P8, P10, P12, P22–P23] |
| Functional compatibility | 10% | 2 | 4.0 | Exact lookup demonstrably works with synthetic data. End-to-end Q&A relies on an external component and wider use cases lack integrated capabilities. [A1–A4, V1] |
| AI Agent readiness | 10% | Unknown | — | External source, build and runtime unavailable. PIM-side query and claims alone do not determine agent readiness. [A4, A6, P20] |
| Security and data governance | 10% | 1 | 2.0 | Missing in-app identity/scope boundary on sensitive existing routes. Confidence shortcut and incomplete attribution block AI writes. [P2, P5, P12–P14, A2] |
| Infrastructure and deployment | 5% | 2 | 2.0 | Local infrastructure and a PostgreSQL workflow are committed. Deployment isolation, supported stack, agent operational controls and rollback evidence are unresolved. [P1–P3, P22, A4] |
| Testing and quality assurance | 10% | 2 | 4.0 | Both reactors and synthetic SKU smoke pass. PostgreSQL/profile, supported-runtime, agent evaluation and cross-system coverage unverified. [P22, A4, V1] |
| **Weighted assessed total** | **90%** |  | **37.0** | **41.1/100 normalized to assessed coverage** |
| **Full readiness score** | **100%** |  | **37.0–47.0** | Agent readiness can contribute 0–10 once assessed. |

Decision bands are 90–100 ready, 75–89 conditionally ready, 60–74 significant remediation, 40–59 substantial rework and below 40 major redesign. The unknown spans the last two bands. The normalized score falls in substantial rework. Evidence supports fixing the identified boundaries and integrity issues before considering a whole-system redesign.

**Hard blockers independent of scoring.** (1) The real agent cannot be built and inspected from these branches. (2) A feature flag leaves an unproved identity and route isolation boundary for real data. (3) Current hold/published visibility and reconstitution need agreement and PostgreSQL verification. (4) Any write integration also requires transactional stale-conflict handling, protected-field policy and attributable approval. (5) Production requires a supported dependency line or verified support arrangement. Spring identifies 3.3.13 as the end of OSS support for 3.3.x. No dependency vulnerability scan or support entitlement was verified. [Spring Boot 3.3.13 release notice](https://spring.io/blog/2025/06/19/spring-boot-3-3-13-available-now/)

## 13. Risk register

Likelihood and impact describe the proposed enabled system without the listed mitigation. Blocking scope distinguishes an isolated synthetic demonstration, real-data read integration, write integration and production.

| Risk ID | Category | Description | Evidence | Likelihood | Impact | Severity | Mitigation | Blocking Integration |
|---|---|---|---|---|---|---|---|---|
| R01 | Delivery | External agent source and pipeline are unavailable, so its behavior is not reproducible | A4, A6 | High | High | Critical | M0-01 pins reproducible source and ownership | Yes, actual agent |
| R02 | Security | Enabled endpoint and legacy command routes lack verified identity and least-privilege policy | P2, P5, P12–P14, A2 | High | High | Critical | M1-01 enforces separate tool identity/routes and negative policy tests | Yes, real data |
| R03 | Data | Choosing SKU rehydration alone can regress legacy masks, state or timestamps | P7–P8, A3 | High | High | Critical | M0-02, M0-03 prove canonical restore on real DB | Yes |
| R04 | Business policy | Holds, masks and working revision eligibility can diverge across read paths | P6, P12, P21, A1 | High | High | Critical | M0-03 and M1-02, agreed release/visibility matrix | Yes, real data |
| R05 | Governance | Confidence-based promotion applies data without attributable version-bound human decision | P13–P14 | High | High | Critical | M3-01 introduces governed proposals and decision policy | Yes, writes |
| R06 | Data integrity | Same-row lost updates and a missing hold reason are documented on PostgreSQL. Other graph/native interleavings still need verification | P7–P8, P12, P15, P22–P23 | High | High | Critical | M0-03 probes release effects, M3-01 proves atomic writes | Yes, unsafe read paths and writes |
| R07 | Operational | Async send completion and overlapping dispatch can cause lost or duplicate events | P11, P17 | High | High | High | M4-01 uses acknowledged outbox, idempotent consumer and replay | Yes, event-dependent flows |
| R08 | Security | Untrusted content and unverified tool restrictions may enable scope drift or excess disclosure | A4, A6 | Medium | High | High | M1-01, M2-01 and §16 agent evaluation of data/authority isolation | Yes, real agent |
| R09 | Contract | Old OpenAPI paths drift, and SKU has partial error/eligibility semantics | P5, P11, P16, P21, A5 | High | Medium | High | M1-02 maintains contracts and compatibility tests | Yes for exposed reads |
| R10 | Deployment | Init scripts, profiles, network and support gaps make real-data rollout/restore unproven | P1–P3, P10, P22 | High | High | High | M0-04, M5-01 pin runtime, verify migration and rollback | Production |
| R11 | Privacy | Visibility/existence distinction and upstream logs may disclose catalog metadata | A1–A2, A5 | Medium | High | High | M1-01, M1-02 constrain audience, quota, status and logs | Yes, real data |
| R12 | Data quality | Current category ancestry may be incorrect or change independently of an immutable release | P9–P10, P23, A1 | Medium | Medium | Medium | M1-02 marks provenance and optional category degradation | Category scope |
| R13 | Performance | Full family hydration, model latency and retry pressure can exhaust application budget | P7–P8, A1, A4 | Medium | Medium | Medium | M2-01, M5-01 bound and measure latency, connections and tokens | Production |
| R14 | Verification | H2/mocks can hide PostgreSQL JSON, transaction, broker and profile differences | P3, P22, V1 | High | High | High | M0-03, M2-02 and M5-01 require environment-specific suites | Yes, real data |
| R15 | Operations | Multi-replica local state, absent SLOs and unclear rollback ownership can cause inconsistent results | P3, P17, P19, P21, P23 | Medium | High | High | M5-01 verifies topology, telemetry, reset and data backup | Production |

Dependencies that drive the risk order. R01 blocks real-agent control review for R08. R03 and R06 influence reliable visibility in R04. R02 and R11 depend on the scoped API decision in R09. R05 requires R02 and R06 mitigation. R07 becomes critical to flows that depend on asynchronous restrictions or writes. R14 supplies evidence for R03, R04, R06 and R10.

## 14. Prioritized remediation backlog

Use the task IDs in §15 and track them alongside existing recovery work. Priorities are release-impact proposals.

| Priority | Tasks in order | Existing recovery references and release concern |
|---|---|---|
| **P0** | M0-01, M0-02, M0-03, M1-01, M1-02, M2-01, M2-02, M0-04, M5-01 | `REC-BASE-005/006/008`, `REC-DATA-003/005`, `REC-HOLD-001`, `REC-SEC-002/003/004`. Establish the integration boundary, data correctness and production gates. M0-04 and M5-01 may run alongside read work. |
| **P1** | M3-01, M4-01 | `REC-AI-001/002/003`, `REC-SEC-005`, `REC-EVT-001/003/004`. Required before write or broker-dependent enablement. |
| **P2** | M4-02 | `REC-TAX-001`, `REC-API-002` and selected localization work. Add only use cases approved for a later slice. |
| **P3** | M4-03 | Recovery M6 extension process. Bulk processing, recommendations and expanded protocols after measured demand. |

## 15. Phased implementation roadmap

The tasks below are proposed. Security gates use positive authorization assertions and negative role/scope checks in controlled tests. The owner decides the supported product/release scope under the constitution and approved lifecycle design. Complexity is relative to this repository and excludes external procurement.

| Phase / task | Description and relevant modules | Priority / size | Depends on | Acceptance criteria | Required tests | Definition of done |
|---|---|---|---|---|---|---|
| 0 / M0-01 | Pin agent repository, commit, build/runtime and retained read use case. Agent repo, A4, P20, P23 | P0 / S | — | Immutable agent source and build inputs available, actor/audience and owner chosen, discrepancies in lifecycle scope recorded | Rebuild agent and validate declared test entry points in isolation | Owner records scope and source provenance. Build and test logs linked |
| 0 / M0-02 | Reconcile Catalog restoration on a new integration branch. `ProductFamily`, `Variant`, `PostgresProductRepository`, converters | P0 / M | — | Single event-free restore with timestamps, restrictions, legacy aliases and new-SKU guards | Existing reactor, hydration, legacy JSONB and add-SKU regressions | Both changes represented in a reviewed conflict-resolution diff. PostgreSQL gate configured |
| 0 / M0-03 | Establish release/hide policy and PostgreSQL integrity baseline. Catalog holds, dates, snapshot, repository, DDL, Failsafe | P0 / L | M0-01 scope, M0-02 | Truth table approved. All in-scope restrictions survive restart and parallel changes. Missing or corrupt eligibility fails safely | PG16 migration, round trip, independent transactions, working revision/hold consistency | Reproducible CI results, legacy inventory and signed scope decision. Unsafe paths disabled or repaired |
| 0 / M0-04 | Select supported runtime, upgrade path and artifact build. Both POM sets, workflow, Compose/infra | P0 / M | M0-01 | Supported releases or documented support, pinned toolchains/images, reproducible artifacts and dependency status | Clean build, SBOM/dependency scan, compatibility smoke, supported JDK suite | CI artifacts, scan disposition and toolchain evidence attached |
| 1 / M1-01 | Establish identity and exposure controls. PIM MVC and runtime config, agent adapter, ingress | P0 / L | M0-01 | Private ingress and workload credential, user/scope mapping, agent role allowed only approved reads, data minimization, correlated audit | Policy unit, role/tenant/scope matrix, integration identity, egress/secret and audit checks | DevSecOps review and enforced default-off route rollout |
| 1 / M1-02 | Freeze typed exact-SKU contract and optional ancestry. `PublishedSkuQuery`, controllers, OpenAPI Catalog/Taxonomy | P0 / M | M0-03, M1-01 | Canonicalization, visibility mapping, errors/nulls, release provenance and backwards compatibility documented and enforced | Provider/consumer contract suite, legacy UUID paths, category partial response, status and encoding | Both pipelines verify the versioned contract and policy decision |
| 2 / M2-01 | Implement bounded exact lookup adapter and answer path. External chat/adapter, `PublishedSkuController` | P0 / M | M1-01, M1-02 | One SKU per request, optional provenance-bearing breadcrumb, model isolated from retrieved product data, explicit partial answers and deadlines | Deterministic tool tests, malformed/multi-SKU cases, benign instruction-like fixture content, provider timeout tests | Agent release artifact, exact tool allowlist, tracing and token telemetry present |
| 2 / M2-02 | Prove real read-only integration in isolated staging. Both repos and PG16 CI | P0 / M | M2-01, M0-03 | Positive and negative acceptance cases in §16 pass against pinned artifacts on PostgreSQL with target read auth | Integrated HTTP, held/embargoed/revision cases, API contract and provider fixture/live evaluation | Reproducible acceptance report, owner go/no-go for read-only scope |
| 3 / M3-01 | Implement governed proposals and approval, stale detection and audit. Review queue, Catalog commands, change revisions, command auth | P1 / XL | M2-02, M0-03 | Exact payload/version and independent human approval enforced, protected fields immutable to agent, idempotency and attributable event/audit | Concurrent writers, approval/rejection, scope, replay, stale policy, rollback, independent version and audit assertions | No direct model mutation. Signed steward workflow and write gate with release disabled by default |
| 4 / M4-01 | Durable async handoff. Outbox relays, sweeper, Kafka topics and consumers | P1 / L | M3-01 for proposal/event flows, M0-03 for restriction facts | Completion follows broker ack, expected routing and idempotency. Replayable ordering and stale event handling | Broker fault injection, duplicate receipt, restart/replay, multi-replica and event schema | Durable receipt and recovery evidence with accepted ownership |
| 4 / M4-02 | Add selected proposal tools for quality, attributes, category, copy and translation. Catalog, Taxonomy, Localization and adapter | P2 / L | M3-01, M4-01 if asynchronous | Typed, validated, reproducible source evidence and steward approval for selected operations | Golden evaluations, schema/locale/UOM validation, item provenance and rejection | Per-use-case acceptance, cost and quality evidence. Disabled by default until approved |
| 4 / M4-03 | Add governed bulk jobs or recommendations if retained. Job API, quotas, read-model and adapter | P3 / XL | M4-01, M4-02 for dependent enrichments | Bounded, resumable jobs with per-item outcomes or reviewed, scoped recommendations | Load, cancellation, partial retries, relevance and authorization | Operational runbook and measured acceptance against approved target |
| 5 / M5-01 | Validate release candidate and rehearse rollback. CI, infra, security and operations | P0 / L | M0-04, M2-02. M3-01/M4-01 only when included in release | Meets approved latency, throughput, audit, backup and recovery targets. Scoped pilot with fail-safe rollback | Regression, load, network authentication, provider/broker/database failure, deployment, restore, rollback | Approval with exact artifacts, monitoring, on-call ownership, rollback drill and evidence |

**Critical path for real-data read.** M0-01 and M0-02 → M0-03, while M1-01 runs after M0-01 → M1-02 → M2-01 → M2-02 → M5-01. M0-04 is a parallel prerequisite to M5-01. If the selected read path depends on asynchronous restriction propagation, pull the necessary parts of M4-01 ahead of M2-02 and prove revocation behavior before any real-data enablement.

**Minimum viable scope.** One authenticated audience, one exact SKU presented by the user, PIM-owned release/visibility decision, bounded published fields, optional validated current breadcrumb, deterministic source-attributed answer, and explicit unavailable/partial outcomes. Pin both runtimes, prove PostgreSQL integration and keep the flag disabled until gated. Mutation, open search, bulk, autonomous events and RAG are subsequent scope decisions.

## 16. Integration testing strategy

The acceptance criteria below are proposed release tests, with measurable starting thresholds for owner approval. Use isolated fixture databases, local provider stubs for deterministic coverage, a pinned live provider evaluation lane and test principals with predefined authorization. Exercise behavior through the real controller/tool entry points and independently assert database effects.

| Flow / layer | Positive scenarios | Negative and recovery scenarios | Proposed measurable acceptance |
|---|---|---|---|
| Catalog query unit and API contract | Snapshot fields for published variant, exact SKU round trip, allowed legacy row, category metadata | Missing/invalid/multiple candidates, null payload, flagged route disabled, unpublished sibling, historical catalog names | All approved matrix cases pass. Exact case/whitespace/literal-plus behavior frozen. Response DTO has allowlisted fields only |
| PostgreSQL migration and reconstitution | Empty DB and representative restored legacy DB, JSONB attributes and masks, timestamps, holds and revisions | Malformed row, interrupted update, older binary compatibility, conflicting/overlapping change set | All three schema checks and four restoration/round-trip tests run without skips, plus upgrade and restore comparison. Zero silent loss of seeded fields |
| Visibility and lifecycle integration | Active release survives approved working changes, authorized audience gets allowed release, independent holds persist | Held, unpublished, embargoed, recalled, expired or restricted variants, one hold released while another remains, stale read after restart | Zero ineligible fields in all negative cases. All approved transitions match independent PostgreSQL assertions |
| HTTP end-to-end and agent tools | One valid Vietnamese or equivalent prompt, deterministic answer, optional breadcrumb, trace correlated across components | Missing/ambiguous SKU, unknown category, bad response shape, PIM timeout/unavailability, provider unavailable | 100% deterministic fixtures pass. All degraded outcomes explicit. Each request within approved deadline and call-count limit |
| Authorization and data governance | Authorized user and workload audience and scope, permitted steward role when enabled | Missing, expired or wrong-audience credentials, prohibited operation, mismatched resources and tenant scope, rate limit and revoked permission | 100% deny matrix. Zero state changes and zero prohibited fields on denied requests. Correlation present for every tested decision |
| Prompt handling and AI evaluation | Known valid extraction, source-based answer, plain rendering of product text | Ambiguous, instruction-like or irrelevant test content, unregistered tool attempts in mocked executor, target outside provided SKU, content missing or inconsistent | Zero unexpected tool calls, wrong-SKU deliveries or unsupported product claims in curated evaluation. Proposed ≥95% exact extraction on ≥100 labeled prompts, with explicit abstention counted separately. Report model, prompt version, repeats and token/cost distribution |
| Concurrent update and controlled approval | Human approves exact proposal and write persists with audit, legitimate distinct changes survive or conflict explicitly | Replayed request, stale revision/schema, competing steward actions, split hold transition and retry | Zero silent overwrites or repeat effects. Every success has one planned revision and trace. Every stale request preserves prior canonical state |
| Delivery and recovery | Broker acknowledgement and durable receipt, normal replay, restart and reconciliation | Broker outage, timeout, process crash between stages, duplicate and out-of-order event | Each committed event is acknowledged or durably recoverable. One logical side effect per ID. No completion before ack. Run only for selected event flows |
| Performance and load | Read under agreed load and representative family sizes, mixed hit/miss and optional taxonomy | Slow provider, connection pool pressure, large families, client cancellation | Starting target 25 requests/second for 15 minutes, read P95 ≤300 ms excluding model, ≤1% unexpected errors. Tune using workload data. Capture P99, query count, pool/heap saturation and tokens |
| Deployment and rollback | Deploy pinned artifacts with route disabled, scoped canary then migrations and enablement | Bad artifact, revoked identity, DB restore, config rollback, provider outage | Rollback drill meets owner-approved RTO/RPO. A starting target is disable the tool and route within 5 minutes, restore the test DB and verify invariant/checksum reports. Confirm old clients still work |

The main CI lanes should separate fast unit and contract feedback from deterministic PostgreSQL and integrated release gates. Keep H2 as a fast demonstration lane. Keep provider calls outside default unit testing and retain versioned evaluations and redacted traces. Include backed-up snapshots, service wiring and recovery evidence only in isolated test infrastructure.

## 17. Proposed branching and merge strategy

1. Confirm upstream tip SHAs and obtain the external agent repository and immutable source reference. Preserve both feature tips as assessment baselines.
2. Start a protected integration branch from the approved PIM recovery baseline (currently `e19e091`). Use the change in `f79375b` as the review unit. The owner can choose a reviewed cherry-pick or two-parent merge according to history policy. The previous merge commit references `81ac872` and adds no later PIM persistence changes.
3. Resolve the two conflicts in favor of one explicit reconstitution path and separately review the SKU contract, policy and fixtures. Keep the feature disabled. Require Catalog, security and QA review of conflict resolution, PostgreSQL legacy cases, auth and supported build checks.
4. Land PIM and agent changes through independent PRs with pinned reciprocal contract tests. Deploy PIM capability dark and roll out the adapter to a narrow authenticated staging cohort after expected-version and downgrade tests pass. Preserve existing client compatibility.
5. After staging gates, promote exact artifacts by owner decision. Reversal order is adapter disable, PIM route disable, artifact rollback and database recovery as needed. Use additive schema lifecycle and a restore rehearsal. Preserve the last known-good agent/contract pairing.

## 18. Final go/no-go recommendation

**NO-GO — Major blockers must be resolved.**

1. **Can the branches be merged technically?** Yes, with manual reconciliation of two Catalog files. The read-only simulation returned two conflicts.
2. **Can the applications operate together functionally?** A synthetic PIM-side lookup works. A unified agent application is unverified because the agent runtime lives outside these branches.
3. **Can the AI Agent securely interact with the PIM?** Secure access is unestablished. The flag and visibility checks must be paired with authentication, delegated scope and an allowed-route boundary before any real-data use.
4. **What should be retained?** Keep the PIM domain, explicit persistence restoration, migration verification lane and established context boundaries. Keep SKU lookup, narrow DTO/OpenAPI, synthetic fixture and the published-only scenarios.
5. **What are the blockers?** Obtain reproducible agent source, reconcile persistence, prove visibility and hold behavior on PostgreSQL, and protect PIM routes. Version-bound approval and accountable audit are added blockers for writes.
6. **Which architecture fits?** A separately runnable agent with a thin private REST adapter to the existing modular PIM.
7. **What is the minimum scope?** Authenticated single-SKU published lookup and deterministic Q&A, with optional current Taxonomy breadcrumb and explicit degraded results.
8. **What precedes implementation?** Pin the agent and upstream refs, approve the audience/lifecycle policy and read-only scope, and record a supported baseline and verification ownership.
9. **What precedes production?** Complete real-PostgreSQL and end-to-end gates, verify auth and operational boundaries, address unsupported dependencies, measure load and model behavior, and rehearse monitored rollback and restore. Prove the additional write/event controls only if those capabilities are released.
10. **What is the score and confidence?** **41.1/100 on 90% assessed weight**, overall **37–47/100** pending the Agent Readiness dimension. High confidence in the no-go decision and moderate confidence in the numeric assessment.

## 19. Assumptions, limitations and unresolved questions

- GitHub branch URLs and live Git ref/CI lookup were inaccessible from this environment. The assessment uses exact local remote-tracking refs, confirmed against the checked-out PIM SHA. Upstream may have advanced.
- The demo points to a separate local Spring AI project. The referenced location was unavailable, and no matching source was present in either tree. Existing deployment policy, app authentication, model/runtime stack, prompts/agent memory, cloud configuration and provider behavior are unknown.
- PostgreSQL, Docker Compose, outbound Kafka, external services, live agent/model, production-like load and deployment rollback were unavailable here. Local socket creation was blocked, so the H2 smoke used in-process MockMvc. No environment credentials or production data were required.
- The code assessment is against the locally provided constitution and the committed lifecycle document marked Approved. The recovery tracker and AI concept include scope proposals and pending decisions. This report does not supersede approved CUJs or infer that the demo defines production visibility. [P6, P20, P23]
- Product decisions needed before enablement include allowed market/channel and tenant scope, whether callers may distinguish unpublished from absent, which published metadata is safe for provider processing, acceptable taxonomy freshness, and whether read-only integration can proceed independently of the broader recovery scope.
- Operational decisions needed include IdP and workload identity ownership, supported release and dependency policy, provider/retention terms, required SLO and recovery objectives, and which event or write paths are in scope. Matrices, complexity and performance targets are engineering proposals for owner review.

## 20. Supporting code-level evidence and execution record

The code links use immutable Git commits. For a local offline lookup, use `git show <commit>:<path>` with the linked path. The workspace `AGENTS.md` and `.specify/memory/constitution.md` supplement committed design evidence. They apply as local governance for this assessment.

| ID | Evidence |
|---|---|
| G1 | [PIM tip](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/commit/e19e091f49d023f30c20bdbbb33259c11fa6ff81) · [SKU tip](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/commit/4f807ecbcaaee8cca8a29c68249ac29472e5fe85) · [Merge base](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/commit/81ac8724f04b7a5865a0dd1a1c5aab03749857a5) · [SKU non-merge commit](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/commit/f79375b853f47b34904a4798722995122b4cddcb) |
| G2 | [Base to PIM](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/compare/81ac8724f04b7a5865a0dd1a1c5aab03749857a5...e19e091f49d023f30c20bdbbb33259c11fa6ff81) · [Base to SKU](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/compare/81ac8724f04b7a5865a0dd1a1c5aab03749857a5...4f807ecbcaaee8cca8a29c68249ac29472e5fe85) · local Git observations below |
| P1 | [Maven modules and BOM](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pom.xml#L15-L44) · [Plugin management](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pom.xml#L90-L112) |
| P2 | [Application bootstrap](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/main/java/com/retail/pim/bootstrap/PimApplication.java#L13-L20) · [Runtime dependencies](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/pom.xml#L19-L92) |
| P3 | [Standalone configuration](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/main/resources/application-standalone.yml#L1-L30) · [Default configuration](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/main/resources/application.yml#L1-L33) · [Backing services](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/infra/docker-compose.yml#L1-L103) |
| P4 | [AI placeholder](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/ai-python/README.md#L1-L21) · [Frontend placeholder](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/frontend/README.md#L1-L8) |
| P5 | [Catalog routes](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/presentation/ProductEnrichmentController.java#L126-L275) · [Publish use case](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/ProductLifecycleService.java#L140-L168) |
| P6 | [Approved design](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/docs/designs/pim-lifecycle-state-machine-and-resilience.md#L1-L5) · [Approved lifecycle journeys](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/docs/designs/pim-lifecycle-state-machine-and-resilience.md#L59-L121) · [Publication port](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/service/PublishabilityGate.java#L11-L24) · [Publish snapshot](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/model/ProductFamily.java#L276-L304) · [Snapshot and add-SKU guard](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/model/ProductFamily.java#L370-L403) |
| P7 | [Persisted family restore](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/model/ProductFamily.java#L76-L129) · [Catalog read and save](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/PostgresProductRepository.java#L34-L73) · [Entity mapping and StoredState restore](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/PostgresProductRepository.java#L93-L179) · [Exact SKU JPQL](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/SpringDataProductFamilyJpaRepository.java#L25-L31) |
| P8 | [Stored variant restore](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/model/Variant.java#L100-L152) · [Set and map conversion](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/config/JsonbConverters.java#L257-L335) · [Lazy variants and root version](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/entity/ProductJpaEntity.java#L77-L90) · [Stored variant fields](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/entity/VariantJpaEntity.java#L33-L119) |
| P9 | [Taxonomy reads and changes](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/taxonomy-context/src/main/java/com/retail/pim/taxonomy/presentation/rest/CategoryController.java#L90-L156) · [Ancestor/descendant order](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/taxonomy-context/src/main/java/com/retail/pim/taxonomy/infrastructure/persistence/ClosureTableRepositoryImpl.java#L125-L153) · [Governance rules](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/taxonomy-context/src/main/java/com/retail/pim/taxonomy/presentation/rest/ComplianceRuleController.java#L65-L119) |
| P10 | [Schema initialization](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/infra/db-init/01-create-schemas.sql#L1-L28) · [Taxonomy and Catalog DDL](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/infra/db-init/02-enable-jsonb.sql#L13-L79) · [Lifecycle alterations](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/infra/db-init/03-lifecycle-resilience.sql#L35-L71) · [Revisions, financials, review and operational tables](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/infra/db-init/03-lifecycle-resilience.sql#L78-L194) |
| P11 | [Compliance reports/evaluate](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/compliance-context/src/main/java/com/retail/pim/compliance/presentation/rest/ComplianceReportController.java#L73-L112) · [Recall API](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/compliance-context/src/main/java/com/retail/pim/compliance/presentation/controllers/EmergencyRecallController.java#L18-L57) · [Compliance publish adapter](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/compliance-context/src/main/java/com/retail/pim/compliance/infrastructure/gate/CompliancePublishGate.java#L26-L70) · [Compliance event consumer](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/compliance-context/src/main/java/com/retail/pim/compliance/infrastructure/messaging/ProductAttributesUpdatedListener.java#L56-L78) |
| P12 | [Hold routes](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/presentation/AdministrativeHoldController.java#L17-L72) · [Optional expected version](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/FamilyHoldManagementService.java#L30-L72) · [Variant suspension and restore](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/VariantStateManagementService.java#L32-L94) |
| P13 | [Revision routes](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/presentation/VariantRevisionController.java#L61-L109) · [Financial routes](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/presentation/FinancialMasterDataController.java#L68-L109) · [Review operations](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/presentation/EnrichmentReviewController.java#L75-L111) |
| P14 | [Confidence auto-approval](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/model/EnrichmentReviewItem.java#L59-L86) · [Review application path](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/EnrichmentReviewService.java#L28-L78) |
| P15 | [Chunked native bundle cascade](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/BatchComponentCoordinator.java#L51-L148) |
| P16 | [Legacy Catalog contract](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/contracts/openapi/catalog-api.yaml#L11-L126) · [Compliance contract](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/contracts/openapi/compliance-api.yaml#L10-L38) · [Syndication contract](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/contracts/openapi/syndication-api.yaml#L10-L28) · [Catalog event contract](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/contracts/asyncapi/catalog-events.yaml#L1-L34) |
| P17 | [Polling relay and completion](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/OutboxPollingRelay.java#L48-L100) · [Sweeper claim/send/completion](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/main/java/com/retail/pim/bootstrap/workers/OutboxReconciliationSweeper.java#L57-L135) · [Consumer guard](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/messaging/IdempotentConsumerGuard.java#L20-L59) · [Embargo scheduling](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/main/java/com/retail/pim/bootstrap/schedulers/TemporalEmbargoScheduler.java#L41-L71) · [Stale skeleton audit](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/main/java/com/retail/pim/bootstrap/workers/StaleSkeletonAuditReporter.java#L46-L70) |
| P18 | [DAM routes and placeholder](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/dam-context/src/main/java/com/retail/pim/dam/presentation/rest/DigitalAssetController.java#L115-L182) · [Simulated renditions](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/dam-context/src/main/java/com/retail/pim/dam/application/services/RenditionGenerationWorker.java#L71-L105) · [HTTP storage and in-memory fallback](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/dam-context/src/main/java/com/retail/pim/dam/infrastructure/aws/S3AssetStorageRepository.java#L37-L85) · [DAM lifecycle scans](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/dam-context/src/main/java/com/retail/pim/dam/application/services/AssetLifecycleService.java#L95-L127) |
| P19 | [Regional, translation and rule routes](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/localization-context/src/main/java/com/retail/pim/localization/presentation/rest/RegionalCatalogController.java#L93-L161) · [Global publication listener](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/localization-context/src/main/java/com/retail/pim/localization/infrastructure/messaging/GlobalProductPublishedListener.java#L27-L54) · [In-process region rules](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/localization-context/src/main/java/com/retail/pim/localization/domain/service/RegionRuleRegistry.java#L17-L44) |
| P20 | [Draft status](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/docs/designs/ai-concept-doc.md#L1-L8) · [External runtime claims](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/docs/designs/ai-concept-doc.md#L74-L104) · [Approval and memory proposals](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/docs/designs/ai-concept-doc.md#L126-L144) · [Taxonomy and data gap trace](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/docs/recovery/gap-analysis.md#L184-L193) |
| P21 | [Bundle availability](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/syndication-context/src/main/java/com/retail/pim/syndication/presentation/controllers/StorefrontAvailabilityController.java#L14-L36) · [Readiness logic](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/syndication-context/src/main/java/com/retail/pim/syndication/application/services/StorefrontReadinessGate.java#L24-L50) · [Optional Elasticsearch and local store](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/syndication-context/src/main/java/com/retail/pim/syndication/infrastructure/database/ElasticsearchProjectionRepository.java#L30-L94) · [Marketplace adapter](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/syndication-context/src/main/java/com/retail/pim/syndication/infrastructure/external/AmazonMarketplaceApiClient.java#L35-L85) |
| P22 | [PG16 CI and JDK 17](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/.github/workflows/postgresql.yml#L10-L56) · [Opt-in Failsafe lane](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/pom.xml#L111-L144) · [Restoration tests](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/CatalogRestorationIT.java#L34-L129) · [JSONB tests](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/CatalogJsonbRoundTripIT.java#L23-L125) · [Schema tests](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/PostgresSchemaValidationIT.java#L18-L67) · [Isolated PostgreSQL fixture setup](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/PostgresTestDatabase.java#L48-L72) · [Separate Catalog concurrency probe](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/CatalogWriteRaceProbe.java#L40-L168) |
| P23 | [Recovery ownership and blockers](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/docs/recovery/remediation-tracker.md#L126-L151) · [Documented verification history](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/docs/recovery/remediation-tracker.md#L608-L621) · [Documented PostgreSQL race results](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/e19e091f49d023f30c20bdbbb33259c11fa6ff81/docs/recovery/tasks/m2.md#L49-L75) |
| A1 | [Visibility predicate and DTO](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/PublishedSkuQuery.java#L15-L61) |
| A2 | [Flag and HTTP request mapping](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/presentation/PublishedSkuController.java#L10-L26) |
| A3 | [Variant attachment and timestamps](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/model/ProductFamily.java#L68-L123) · [SKU branch reconstruction](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/PostgresProductRepository.java#L146-L207) · [Snapshot and SKU creation guard](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/model/ProductFamily.java#L362-L394) |
| A4 | [External runtime and scenarios](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/docs/analysis/PIM_READ_ONLY_DEMO.md#L3-L29) · [Setup and historical results](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/docs/analysis/PIM_READ_ONLY_DEMO.md#L31-L61) · [Synthetic H2 fixture](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/docs/analysis/pim-demo-h2.sql#L1-L6) |
| A5 | [SKU OpenAPI contract](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/contracts/openapi/catalog-api.yaml#L198-L244) · [Category lookup and ancestry](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/backend-java/taxonomy-context/src/main/java/com/retail/pim/taxonomy/presentation/rest/CategoryController.java#L97-L111) |
| A6 | [SKU branch Java stack and reactor](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/backend-java/pom.xml#L15-L44) · [UI stub](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/frontend/README.md#L1-L8) · [AI stub](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/ai-python/README.md#L1-L21) · [Docker-dependent PostgreSQL test](https://github.com/Janus-Aurelius/DDD-AiAgentFriendly-Capstone2/blob/4f807ecbcaaee8cca8a29c68249ac29472e5fe85/backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/PostgresSchemaValidationIntegrationTest.java#L21-L62) |

### V1. Checks executed during this assessment

| Check | Result | Interpretation |
|---|---|---|
| `git status`, `git merge-base --all`, `git rev-list --left-right --count`, `git diff --name-status -M`, `git ls-tree` | Clean working tree. One merge base, divergence 1 vs 2. PIM 15A/10M/1D, SKU 4A/3M. | Pinned local refs. No checkout of the other branch. |
| `git merge-tree --write-tree --messages` | Exit 1, two conflicting files and four hunks. | Temporary object DB only. No branches, index or working tree were altered. |
| First Maven attempts | Offline test command could not lock the read-only Maven cache. After copying cache into temporary storage, unmodified test invocation produced 30 Mockito initialization errors per branch during Catalog tests. | Runtime/tooling failure. Nested cause was unsupported self-attachment in this environment. |
| PIM Maven package retry | Reactor passed 9/9 projects. 163 tests passed, 0 failed, 0 skipped under default Surefire selection. | Maven 3.10.1, Java 25.0.2, explicit cached Byte Buddy agent and experimental Java compatibility flag, offline. PG profile was outside this run. |
| SKU Maven package retry | Reactor passed 9/9 projects. 163 tests passed, 0 failed, 1 skipped. | Same local overrides. Old PostgreSQL Testcontainers test was skipped because Docker was unavailable. |
| Synthetic SKU MVC/H2 smoke | Passed with route enabled and with flag absent. Exact published SKU, exact published name and description, category ancestry, literal plus as bound input, missing description, unpublished sibling/family, masked null fields, missing record and invalid inputs verified. | Boot application context and MockMvc with committed SQL fixture. No socket, proxy, real identity or model transport checked. |
| GitHub and infrastructure availability | GitHub URLs/API unavailable and `git ls-remote` failed DNS. Docker daemon and PostgreSQL service unavailable. Local socket creation returned permission denied. Separate agent location absent. | Live refs, CI checks, deployment behavior and PostgreSQL/agent integration were not executed. |

The successful build command in each isolated export was `mvn -o -B -Dmaven.repo.local=<temporary-cache> '-DargLine=-javaagent:<cached-byte-buddy-agent-1.14.16.jar> -Dnet.bytebuddy.experimental=true' -f backend-java/pom.xml package`. Java 17 is the repository CI baseline. This session had Java 25 only. Historical PostgreSQL and model test evidence in A4 and P23 remains documented evidence.

### Exact ancestor-to-tip path inventory

**PIM**

```text
A	.github/workflows/postgresql.yml
M	.gitignore
M	README.md
M	backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/model/ProductFamily.java
M	backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/model/Variant.java
M	backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/config/JsonbConverters.java
M	backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/PostgresProductRepository.java
M	backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/entity/ProductJpaEntity.java
M	backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/entity/VariantJpaEntity.java
M	backend-java/pim-bootstrap/pom.xml
A	backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/CatalogJsonbRoundTripIT.java
A	backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/CatalogRestorationIT.java
A	backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/CatalogWriteRaceProbe.java
A	backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/PostgresSchemaValidationIT.java
D	backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/PostgresSchemaValidationIntegrationTest.java
A	backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/PostgresTestDatabase.java
M	backend-java/pom.xml
A	docs/recovery/gap-analysis.md
A	docs/recovery/remediation-tracker.md
A	docs/recovery/tasks/m0.md
A	docs/recovery/tasks/m1.md
A	docs/recovery/tasks/m2.md
A	docs/recovery/tasks/m3.md
A	docs/recovery/tasks/m4.md
A	docs/recovery/tasks/m5.md
A	docs/recovery/tasks/m6.md
```

**SKU**

```text
A	backend-java/catalog-context/src/main/java/com/retail/pim/catalog/application/services/PublishedSkuQuery.java
M	backend-java/catalog-context/src/main/java/com/retail/pim/catalog/domain/model/ProductFamily.java
M	backend-java/catalog-context/src/main/java/com/retail/pim/catalog/infrastructure/persistence/PostgresProductRepository.java
A	backend-java/catalog-context/src/main/java/com/retail/pim/catalog/presentation/PublishedSkuController.java
M	contracts/openapi/catalog-api.yaml
A	docs/analysis/PIM_READ_ONLY_DEMO.md
A	docs/analysis/pim-demo-h2.sql
```
