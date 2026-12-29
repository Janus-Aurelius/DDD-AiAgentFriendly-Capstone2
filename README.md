# DDD AI-Agent Friendly PIM Platform (Capstone 2)

A Java product information management backend with DDD, ports and adapters, and a governed supplier-to-release workflow. The recovery lab verifies the selected PIM channel with synthetic data.

Start with the [live recovery roadmap](docs/recovery/remediation-tracker.md), [team handoff](docs/recovery/team-recovery-handoff.md), and [repository context map](docs/context-map.md). Repository workflow is governed by [AGENTS.md](AGENTS.md) and the [constitution](.specify/memory/constitution.md).

## Repository structure

| Path | Where to look |
| --- | --- |
| [backend-java/](backend-java/) | Maven reactor, bounded contexts, the recovery executable in `pim-bootstrap`, and integration tests |
| [contracts/](contracts/) | [Recovery HTTP contract](contracts/openapi/recovery-api.yaml) and [Catalog recovery event v1 schema](contracts/asyncapi/catalog-recovery-fact-v1.schema.json) |
| [infra/](infra/) | [PostgreSQL Compose](infra/docker-compose.yml), [Kafka routing lab](infra/docker-compose.recovery-kafka.yml), and schema and recovery scripts |
| [docs/recovery/](docs/recovery/) | Decisions, task implementation records, lab evidence, and the [restore and replay runbook](docs/recovery/lab-restore-runbook.md) |
| [docs/repo-docs/](docs/repo-docs/) | Historical Phase 1 walkthrough and code map |
| [ai-python/](ai-python/) and [frontend/](frontend/) | Reserved workspaces. Live agent connection and steward UI are tracked separately. |

## Quick start

Run commands from the repository root. The default Compose service is PostgreSQL 16 on loopback. For a disposable lab, start it with:

```bash
docker compose -f infra/docker-compose.yml config --quiet
docker compose -f infra/docker-compose.yml up --wait postgres
docker compose -f infra/docker-compose.yml exec postgres pg_isready -U pim_user -d pim_db
```

The checked-in Compose values are synthetic fixture credentials. First boot of an empty volume applies the ordered scripts in [infra/db-init](infra/db-init/). Use the lab runbook for restore and upgrade rehearsals with dedicated synthetic targets.

### Isolated backend verification

Use JDK 17 and Maven 3.10.1 from a clean checkout of the repository. The executable module is `pim-bootstrap`. Its jar starts a loopback-only recovery runtime with `GET /health` and a database connectivity check. Full PIM context assembly is available to repository tests. The separate Catalog launcher exits before starting Spring. Compose starts PostgreSQL by default. The optional infrastructure services use the explicit `integrations` profile. The recovery jar exposes the health contract only. The full workflow, relay, and projection run in isolated PostgreSQL and Kafka fixtures.

```bash
mvn -f backend-java/pom.xml -B clean verify
docker compose -f infra/docker-compose.yml config --quiet
```

For a PostgreSQL startup check, use the disposable Compose database above or a separately provisioned fixture. Set `DB_PORT`, `DB_NAME`, `DB_USER`, and `DB_PASSWORD` to match that fixture. The `prod` profile selects PostgreSQL.

```bash
DB_HOST=127.0.0.1 java -jar backend-java/pim-bootstrap/target/pim-bootstrap-1.0.0-SNAPSHOT.jar \
  --spring.profiles.active=prod --server.port=0 \
  --spring.datasource.hikari.connection-timeout=2000
```

Set `HTTP_PORT` to the logged port and check readiness in a second terminal.

```bash
curl -fsS "http://127.0.0.1:$HTTP_PORT/health"
```

Expect `status: UP`. Repeat the Java startup with `DB_NAME` set to a nonexistent database to check that startup fails. The default `standalone` profile uses disposable H2. Schema validation and full business infrastructure checks run in the separate test fixtures.

The [PostgreSQL CI workflow](.github/workflows/postgresql.yml) runs the reactor with the `postgresql-it` Maven profile. For a local run, set `PIM_TEST_POSTGRES_URL` to the maintenance database JDBC URL on a disposable PostgreSQL 16 instance (for example, `jdbc:postgresql://127.0.0.1:55432/postgres`). Set `PIM_TEST_POSTGRES_USER=pim_user` to match the SQL grants and set `PIM_TEST_POSTGRES_PASSWORD` to the fixture password. The fixture account needs to create and drop databases and install the extensions in `infra/db-init`. The tests create and remove their own databases.

```bash
mvn -f backend-java/pom.xml -B -Ppostgresql-it clean verify
```

See the [readiness verification record](docs/recovery/tasks/m4.md#rec-ops-002) for the bounded recovery check after database reconnection.

---

## Verified workflow and gates

```mermaid
flowchart LR
    Operator["Local operator"] --> Health["Packaged GET /health"]
    Health --> Database["PostgreSQL connection check"]
    Fixture["Signed lab client"] --> Release["Governed release and hold commands"]
    Release --> Outbox[("PostgreSQL outbox")]
    Outbox --> Kafka["Kafka recovery stream v1"]
    Kafka --> Projection[("PostgreSQL inbox and projection")]
```

- Catalog owns family and SKU state, Taxonomy owns typed schema versions, and Compliance owns scoped policy and hold decisions. The [context map](docs/context-map.md) links the design and module boundaries.
- The [signed supplier-to-release test](docs/recovery/tasks/m3.md#rec-test-002) verifies review authority, historical releases, and committed outbox facts. The [delivery and recovery test](docs/recovery/tasks/m4.md#rec-test-003) verifies the selected Kafka channel, projection, restart, and replay.
- [Live agent integration](docs/recovery/tasks/m5.md#rec-ai-004) and the [steward UI](docs/recovery/tasks/m5.md#rec-ui-001) have separate approval and verification gates. The [PIM, Medallion, and agent pilot](docs/recovery/pim-medallion-agent-pilot.md) records the approved analytical direction.
