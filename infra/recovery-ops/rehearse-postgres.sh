#!/usr/bin/env bash
# Synthetic lab only. Creates and removes its own unexposed disposable PostgreSQL container.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
umask 077
work=$(mktemp -d)
container="pim-ops003-${work##*.}"
cleanup() {
    if [[ -s "$work/container.id" ]]; then
        docker rm -fv "$(cat "$work/container.id")" >/dev/null 2>&1 || true
    fi
    rm -rf "$work"
}
trap cleanup EXIT
start=$SECONDS
docker run -d --cidfile "$work/container.id" --name "$container" --network none     -e POSTGRES_PASSWORD=disposable-fixture -e POSTGRES_USER=pim_user postgres:16-alpine >/dev/null
wait_for_postgres() {
    for ((i=0; i<60; i++)); do
        if docker exec "$container" pg_isready -h 127.0.0.1 -U pim_user -d postgres >/dev/null; then
            return
        fi
        sleep 1
    done
    echo 'PostgreSQL did not become ready' >&2
    return 1
}
wait_for_postgres
sql() { docker exec -i "$container" psql -X -qAt -v ON_ERROR_STOP=1 -U pim_user -d "$1"; }
maintenance() { printf '%s\n' "$1" | sql postgres; }
maintenance 'CREATE DATABASE source_lab; CREATE DATABASE restored_lab; CREATE DATABASE fresh_lab; CREATE DATABASE checkpoint_lab;'
baseline=e9c43d7
for script in infra/db-init/0*.sql infra/db-init/1*.sql infra/db-init/2[0-2]*.sql; do
    git show "$baseline:$script" | sql source_lab
done
for script in infra/db-init/*.sql; do
    sql fresh_lab <"$script"
done

sql source_lab <<'SQL'
INSERT INTO catalog.family_release
(release_id, family_id, release_version, category_id, schema_version, market, channel, publisher_issuer, publisher_subject, payload)
VALUES ('00000000-0000-0000-0000-000000000003','00000000-0000-0000-0000-000000000001',
        1,'00000000-0000-0000-0000-000000000002',1,'VN','ONLINE','lab','publisher','{}');
INSERT INTO compliance.scoped_hold (hold_id, family_id, reason, placement_evidence, placed_issuer, placed_subject)
VALUES ('00000000-0000-0000-0000-000000000004','00000000-0000-0000-0000-000000000001',
        'synthetic hold','00000000-0000-0000-0000-000000000005','lab','operator');
INSERT INTO catalog.recovery_fact_counter VALUES ('00000000-0000-0000-0000-000000000001',2);
INSERT INTO catalog.recovery_fact_outbox (event_id, family_id, sequence, topic, envelope, status, attempts)
VALUES ('00000000-0000-0000-0000-000000000006','00000000-0000-0000-0000-000000000001',
            1,'catalog.recovery.facts.v1','{"fixture":"released"}','ACKNOWLEDGED',0),
       ('00000000-0000-0000-0000-000000000007','00000000-0000-0000-0000-000000000001',
            2,'catalog.recovery.facts.v1','{"fixture":"held"}','PENDING',2);
SQL
snapshot() {
    sql "$1" <<'SQL'
SELECT to_jsonb(t) FROM catalog.family_release t ORDER BY release_id;
SELECT to_jsonb(t) FROM compliance.scoped_hold t ORDER BY hold_id;
SELECT to_jsonb(t) FROM catalog.recovery_fact_counter t ORDER BY family_id;
SELECT to_jsonb(t) FROM catalog.recovery_fact_outbox t ORDER BY event_id;
SQL
}
snapshot source_lab >"$work/before"
docker exec "$container" pg_dump -U pim_user -Fc source_lab >"$work/rehearsal.dump"
if head -c 12 "$work/rehearsal.dump" | docker exec -i "$container" pg_restore -U pim_user     --exit-on-error --single-transaction -d restored_lab 2>"$work/failed.log"; then
    echo 'Truncated archive unexpectedly restored' >&2
    exit 1
fi
test "$(printf "%s\n" "SELECT to_regclass('catalog.family_release') IS NULL" | sql restored_lab)" = t
docker exec -i "$container" pg_restore -U pim_user --exit-on-error --single-transaction     -d restored_lab <"$work/rehearsal.dump"
snapshot restored_lab >"$work/restored"
cmp "$work/before" "$work/restored"

for _ in 1 2; do
    for script in infra/db-init/2[3-5]*.sql; do
        sql restored_lab <"$script"
    done
done
snapshot restored_lab >"$work/upgraded"
cmp "$work/before" "$work/upgraded"
for database in fresh_lab restored_lab; do
    docker exec "$container" pg_dump -U pim_user --schema-only "$database" |
        sed -E '/^\\(un)?restrict /d' >"$work/$database.schema"
done
cmp "$work/fresh_lab.schema" "$work/restored_lab.schema"
sql restored_lab <<'SQL'
INSERT INTO syndication.recovery_cursor VALUES ('00000000-0000-0000-0000-000000000001',1);
INSERT INTO syndication.recovery_inbox (event_id, family_id, sequence, envelope)
SELECT event_id, family_id, sequence, envelope FROM catalog.recovery_fact_outbox WHERE sequence = 1;
INSERT INTO syndication.recovery_effect (family_id, effect_key, envelope)
SELECT family_id, 'release', envelope FROM syndication.recovery_inbox;
INSERT INTO syndication.recovery_quarantine (partition_id, broker_offset, family_id, reason)
VALUES (0,2,'00000000-0000-0000-0000-000000000001','GAP');
SQL
checkpoint() {
    snapshot "$1"
    sql "$1" <<'SQL'
SELECT to_jsonb(t) FROM syndication.recovery_cursor t ORDER BY family_id;
SELECT to_jsonb(t) FROM syndication.recovery_inbox t ORDER BY event_id;
SELECT to_jsonb(t) FROM syndication.recovery_effect t ORDER BY family_id, effect_key;
SELECT to_jsonb(t) FROM syndication.recovery_quarantine t ORDER BY partition_id, broker_offset;
SQL
}
checkpoint restored_lab >"$work/checkpoint.before"
docker exec "$container" pg_dump -U pim_user -Fc restored_lab >"$work/checkpoint.dump"
docker exec -i "$container" pg_restore -U pim_user --exit-on-error --single-transaction \
    -d checkpoint_lab <"$work/checkpoint.dump"
docker restart "$container" >/dev/null
wait_for_postgres
checkpoint checkpoint_lab >"$work/checkpoint.after"
cmp "$work/checkpoint.before" "$work/checkpoint.after"
printf 'PostgreSQL %s restore, failed archive retry, repeatable upgrade, and checkpoint restart passed in %ss.\n'     "$(printf 'SHOW server_version;\n' | sql restored_lab)" "$((SECONDS - start))"
