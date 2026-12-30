#!/bin/sh
# Connect as a named operator through the usual libpq PG* settings or PGSERVICE.
set -eu
export PGCONNECT_TIMEOUT=3
export PGOPTIONS="-c statement_timeout=2000 -c lock_timeout=1000"
case "${1:-}" in
    inspect)
        exec psql -X -v ON_ERROR_STOP=1 -f /dev/fd/3 3<<'SQL'
SELECT * FROM recovery_ops.failed_delivery ORDER BY recorded_at, event_id LIMIT 100;
SELECT * FROM recovery_ops.quarantine ORDER BY partition_id, broker_offset LIMIT 100;
SQL
        ;;
    redrive)
        exec psql -X -v ON_ERROR_STOP=1 -f /dev/fd/3 3<<'SQL'
\prompt 'Event UUID: ' event_id
\prompt 'Operational reason (exclude sensitive data): ' reason
SELECT recovery_ops.redrive(:'event_id'::uuid, :'reason') AS outcome;
SQL
        ;;
    *)
        printf '%s\n' 'Usage: operator.sh inspect|redrive' >&2
        exit 2
        ;;
esac
