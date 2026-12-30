# PIM recovery lab restore and replay

Use this runbook with synthetic data and a disposable PostgreSQL 16 target. The PIM operator owns the backup and may halt the rehearsal. A cutover that affects retained data or external consumers requires a separate owner decision and a verified data and offset manifest.

## Preflight and startup

- Record the source and candidate revisions, database name, PostgreSQL version, enabled profiles, and designated broker and consumer group. Verify that the target is empty and isolated. The rehearsal compares schema scripts 01–22 from `e9c43d7` with the candidate scripts 23–25.
- Validate the Compose definition with `docker compose -f infra/docker-compose.yml config --quiet`. Use the [packaged startup procedure](../../README.md#isolated-backend-verification) and the `prod` profile for PostgreSQL. Check loopback `/health` and verify the expected schemas, PostgreSQL version, and restricted operator grants before enabling any worker. The packaged health check covers PostgreSQL only.
- Provision separate identities for database administration, relay, consumer, and named operators. Use the disposable [Kafka routing lab](../../infra/docker-compose.recovery-kafka.yml) to check role boundaries. Keep passwords in local secret storage and record connection names in the evidence. Keep business and agent exposure gated.

## Backup, restore and upgrade

Run `infra/recovery-ops/rehearse-postgres.sh` at the repository root. It creates its own network-isolated PostgreSQL container and deletes its synthetic archives and container at exit.

For a manual rehearsal, quiesce fixture writers and delivery workers. Record the highest committed sequence per family, acknowledged outbox identities and broker positions, projection cursors, quarantine records, and broker group offsets while paused. Where authority and projection checkpoints differ, record both. Store the revision, watermark and archive path together with access restricted to the operator.

1. Create a custom archive with `pg_dump -Fc -f "$LAB_BACKUP" "$LAB_SOURCE_DSN"`. Capture sorted before-state summaries of releases, active holds, pending or failed events, inbox, projection, and quarantine. Use service names or a protected libpq password file.
2. Provision roles on the isolated target and restore into an empty database using `pg_restore --single-transaction --exit-on-error -d "$LAB_TARGET_DSN" "$LAB_BACKUP"`. Compare the summaries before starting workers. For a failed archive or mismatch, keep the source paused, retain the failure evidence, and use a new empty target with a verified backup.
3. For the pinned baseline only, apply candidate scripts 23–25 in numeric order. Compare its schema with fresh initialization and repeat the scripts to check idempotence. The general migration runner remains parked. Use a restore into a fresh target for rollback and preserve the original backup until acceptance.
4. After restore, check readiness and confirm release identities, schema and release versions, active holds, immutable evidence, pending retries, inbox and quarantine. Use the authorized [operator command](../../infra/recovery-ops/operator.sh) for inspection. Resume workers only after the checkpoint checks pass.

## Replay and completion

The database archive does not transfer Kafka group offsets. Verify broker identity, topic partitioning, retention, and actual group offsets separately. Keep automatic offset reset disabled in the retained lane. If those offsets are inconsistent with the restored inbox or the needed log has expired, stop and ask the PIM owner to select a safe checkpoint or an isolated replay. Compare the rebuilt family cursors to the authoritative journal, retaining any active hold. A repeated delivery must preserve the original event ID and produce one durable effect. Check outbox age and failure metrics after resuming, and record elapsed operator time without treating it as an SLA.

The Maven PostgreSQL lane exercises the real transactional inbox and Kafka replay with disposable credentials. See the [task evidence](tasks/m4.md#rec-ops-003) for the exact checks exercised. A future semantic or GraphQL adapter must preserve unavailable and withheld outcomes during the restore window. Agent recovery checks use approved synthetic business fixtures and have no reason to consume database archives, Kafka credentials, offsets, or operator tooling.

## Disposable semantic verification

The SEM-001 connected profile can use either the approved container lab or a disposable native PostgreSQL 16 instance bound to loopback, with the existing embedded Kafka fixture. The native lane validates the same selected SQL and provider/consumer behavior under the Maven PostgreSQL profile. Retain Docker/Compose startup and bind checks, mounted-volume restore and service-network tests for the applicable deployment or retained-data gate. Use only approved disposable credentials with the [SEM-001 verification command](../../analytics/semantic-lab/verify-connected.sh). [Environment and acceptance scope](semantic-workstream.md#environment-and-evaluation-boundary)
