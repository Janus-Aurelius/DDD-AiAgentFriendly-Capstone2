# Repository Context Map

Minimal navigation map for humans and AI agents. Use this file to locate authoritative specs, code, contracts, and known contradictions without loading the entire repository.

> **Authority Notice:** The presence of a document in this repository does not establish its authority. Where implementation, audits, and design documents disagree, both are preserved here until resolved by the project owner.

---

## 1. Knowledge Navigation

| Knowledge Needed | Source or Evidence Location | When to Consult | Authority or Verification Status |
|---|---|---|---|
| **Governance and current roadmap** | [AGENTS.md](../AGENTS.md), [constitution](../.specify/memory/constitution.md), [live recovery tracker](recovery/remediation-tracker.md), [team handoff](recovery/team-recovery-handoff.md) | Choose work, find owner decisions and check activation scope | Check the live task row and linked decision record |
| **Repository Entry & Local Infra** | [README.md](../README.md), [infra/docker-compose.yml](../infra/docker-compose.yml) | Local setup, service ports, high-level layout | Follow the README for the isolated recovery jar and PostgreSQL test lane |
| **Phase 1 Code Walkthrough & Glossary** | [docs/repo-docs/README.md](./repo-docs/README.md), [docs/repo-docs/code-map.md](./repo-docs/code-map.md), [docs/repo-docs/glossary.md](./repo-docs/glossary.md) | Onboarding onto `ProductFamily`, outbox, and Phase 1 flow | Evidence-linked through commit `ad22dc0` (older than `5bef5a4`–`a2a81e2`) |
| **Product Vision & Enterprise Scope** | [docs/designs/black-box-audit.md](./designs/black-box-audit.md) | Changes to enterprise scope, "Strict Core, Flexible Edges" | Unconfirmed / awaiting human authority sign-off |
| **Core Architecture & Engineering Contracts** | [docs/designs/audit_scoped.md](./designs/audit_scoped.md), [docs/designs/pim-lifecycle-state-machine-and-resilience.md](./designs/pim-lifecycle-state-machine-and-resilience.md) | FSM, outbox, concurrency, or cross-context boundary changes | The lifecycle design is marked approved. Check the recovery decisions for current scope and activation gates. |
| **Baseline Codebase Audits & Gaps** | [docs/black-box-audit-report.md](./black-box-audit-report.md), [docs/technical-audit-report.md](./technical-audit-report.md) | Before fixing persistence, SQL, outbox, or AI-readiness gaps | Baseline findings at `a2a81e2`. Check the live tracker for later closure evidence. |
| **Public HTTP & Event Contracts** | [Recovery HTTP](../contracts/openapi/recovery-api.yaml), [Catalog recovery event v1](../contracts/asyncapi/catalog-recovery-fact-v1.schema.json) | Verify supported HTTP and selected Kafka behavior | Other checked-in contracts include gated business surfaces |
| **Database Schemas & DDL** | [infra/db-init/](../infra/db-init/01-create-schemas.sql), [schema-standalone.sql](../backend-java/pim-bootstrap/src/main/resources/schema-standalone.sql) | Schema, JSONB, outbox, or persistence changes | Implementation evidence; `BatchComponentCoordinator` SQL drift reported in audits |
| **AI Integration & Medallion Brainstorm** | [docs/cross-boundary-workflow.md](./cross-boundary-workflow.md), [docs/designs/ai-concept-doc.md](./designs/ai-concept-doc.md), [docs/archive/design_draft.md](./archive/design_draft.md) | Planning `ai-python/` or `springAI-CapstoneProject1` integration | Draft / Unapproved (competing architectures; 5 open ADRs in `ai-concept-doc.md`) |
| **Verification & Architecture Boundaries** | [ArchUnitBoundaryTest.java](../backend-java/pim-bootstrap/src/test/java/com/retail/pim/bootstrap/architecture/ArchUnitBoundaryTest.java), `backend-java/*/src/test/` | Verifying hexagonal boundaries and unit/integration tests | The Java 17 PostgreSQL CI lane checks compiled boundaries, qualified SQL, and actual foreign-key ownership. See [REC-ARCH-002](./recovery/tasks/m2.md#rec-arch-002). |
| **Historical Audits & Review Artifacts** | [docs/reviews/](./reviews/consolidated_review_report.md), [docs/egm/](./egm/core/architecture-brainstorm-and-context-map.md), earlier `docs/*audit*.md` / `*review*.md`, [master_implementation_plan_tracker.md](./designs/master_implementation_plan_tracker.md) | Checking historical rationale or resolved review decisions | Historical / partially superseded; do not treat as current runtime truth |

---

## 2. Module and Context Relationships

Observed from [backend-java/pom.xml](../backend-java/pom.xml), module `pom.xml` files, [infra/db-init/](../infra/db-init/01-create-schemas.sql), and [contracts/](../contracts/).

| Module or Bounded Context | Responsibility (Observed) | Public Contracts / Interfaces | Relevant Dependencies (Observed) | Evidence |
|---|---|---|---|---|
| **`shared-kernel`** | Pure Java DDD base classes (`AggregateRoot`, `Entity`, `DomainEvent`) and base exceptions | Java library classes | `jakarta.validation-api` only (no Spring/JPA) | [shared-kernel/pom.xml](../backend-java/shared-kernel/pom.xml) |
| **`catalog-context`** | Core PIM domain (`ProductFamily`, `Variant`, `VariantRevision`, `FinancialAttributeHistory`), lifecycle, outbox | [catalog-api.yaml](../contracts/openapi/catalog-api.yaml), [catalog-events.yaml](../contracts/asyncapi/catalog-events.yaml), `Catalog*Facade` | `shared-kernel`; PostgreSQL `catalog` schema | [catalog-context/pom.xml](../backend-java/catalog-context/pom.xml) |
| **`taxonomy-context`** | Category hierarchy (Closure Table) and persisted `ComplianceRule` entities | [taxonomy-api.yaml](../contracts/openapi/taxonomy-api.yaml) | `shared-kernel`; PostgreSQL `taxonomy` schema | [taxonomy-context/pom.xml](../backend-java/taxonomy-context/pom.xml) |
| **`compliance-context`** | Compliance rule evaluation, reports, and emergency lot recalls (Kafka QoS) | [compliance-api.yaml](../contracts/openapi/compliance-api.yaml), [compliance-events.yaml](../contracts/asyncapi/compliance-events.yaml) | `shared-kernel`, **`catalog-context`**, **`taxonomy-context`** (direct Maven deps); PostgreSQL `compliance` schema | [compliance-context/pom.xml](../backend-java/compliance-context/pom.xml) |
| **`dam-context`** | Digital assets, renditions, DRM licenses, S3/MinIO storage adapter | [dam-api.yaml](../contracts/openapi/dam-api.yaml), [dam-events.yaml](../contracts/asyncapi/dam-events.yaml) | `shared-kernel`; PostgreSQL `dam` schema | [dam-context/pom.xml](../backend-java/dam-context/pom.xml) |
| **`localization-context`** | Regional catalog overrides, UOM conversion, translation blocks | [localization-api.yaml](../contracts/openapi/localization-api.yaml), [localization-events.yaml](../contracts/asyncapi/localization-events.yaml) | `shared-kernel`; PostgreSQL `localization` schema | [localization-context/pom.xml](../backend-java/localization-context/pom.xml) |
| **`syndication-context`** | CQRS edge projections, Redis blacklist masking, marketplace clients | [syndication-api.yaml](../contracts/openapi/syndication-api.yaml), [syndication-events.yaml](../contracts/asyncapi/syndication-events.yaml) | `shared-kernel`, **`catalog-context`** (direct Maven dep); Redis; PostgreSQL `syndication` schema | [syndication-context/pom.xml](../backend-java/syndication-context/pom.xml) |
| **`pim-bootstrap`** | Loopback recovery startup, isolated lab wiring, verification | Packaged `GET /health` | All 7 backend modules above | [pim-bootstrap/pom.xml](../backend-java/pim-bootstrap/pom.xml) |
| **`ai-python/`** *(Reserved)* | Planned Phase 3 Python AI / Medallion workspace | *(Placeholder README only)* | Provider contract tracked in [REC-AI-004](recovery/tasks/m5.md#rec-ai-004) | [ai-python/README.md](../ai-python/README.md) |
| **`frontend/`** *(Reserved)* | Planned Phase 6 Merchandising UI | *(Placeholder README only)* | Steward workflow tracked in [REC-UI-001](recovery/tasks/m5.md#rec-ui-001) | [frontend/README.md](../frontend/README.md) |

*(Note: `supplier-context` and `merchandising-context` appear in vision/brainstorm docs, and `VendorItemApprovedListener` exists in `catalog-context`, but neither module exists in `backend-java/pom.xml`.)*

---

## 3. Verified Recovery Paths

- The packaged recovery jar exposes loopback health. [Runtime boundary](recovery/tasks/m1.md#rec-sec-002) · [HTTP acceptance](recovery/tasks/m3.md#rec-api-001)
- The signed supplier-to-release journey and selected Kafka channel are verified in isolated tests. The [delivery record](recovery/tasks/m4.md#rec-test-003) documents replay, rebuild and hold safety. The [lab runbook](recovery/lab-restore-runbook.md) covers backup and restore.
- The [workload record](recovery/tasks/m5.md#rec-test-004) reports PIM authority and projection latency. Live agent transport and steward UI have separate task gates. [Live task inventory](recovery/remediation-tracker.md#8-master-task-index)
