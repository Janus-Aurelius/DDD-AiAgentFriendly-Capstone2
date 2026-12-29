#!/usr/bin/env bash
# Run the synthetic E-08 authority workload using a new loopback-only PostgreSQL service.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$root"
case "${1:-formal}" in
    formal) pilot=false ;;
    pilot) pilot=true ;;
    *) printf '%s\n' 'Usage: measure-e08.sh [formal|pilot]' >&2; exit 2 ;;
esac
container=$(docker run -d --rm -p 127.0.0.1::5432 \
    -e POSTGRES_PASSWORD=disposable-fixture -e POSTGRES_USER=pim_user postgres:16-alpine)
sampler=''
cleanup() {
    if [[ -n "$sampler" ]]; then kill "$sampler" 2>/dev/null || true; fi
    docker stop "$container" >/dev/null 2>&1 || true
}
trap cleanup EXIT
for ((attempt=0; attempt<60; attempt++)); do
    if docker exec "$container" pg_isready -h 127.0.0.1 -U pim_user -d postgres >/dev/null 2>&1; then
        break
    fi
    sleep 1
done
docker exec "$container" psql -U pim_user -d postgres -Atc 'SHOW server_version'
address=$(docker port "$container" 5432/tcp)
export PIM_TEST_POSTGRES_URL="jdbc:postgresql://$address/postgres"
export PIM_TEST_POSTGRES_USER=pim_user PIM_TEST_POSTGRES_PASSWORD=disposable-fixture
java -version
lscpu | awk '/^CPU\(s\):|^Model name:/'
free -b | awk '/^Mem:/ {print "E08 hostMemoryBytes=" $2}'
(
    while true; do
        sample=$(docker stats --no-stream --format 'cpu={{.CPUPerc}} memory={{.MemUsage}} io={{.BlockIO}}' "$container") || sample=unavailable
        printf 'E08 postgresContainer time=%s %s\n' "$(date -u +%FT%TZ)" "$sample"
        sleep 30
    done
) &
sampler=$!
mvn -B -Daether.syncContext.named.factory=noop -f backend-java/pom.xml -Ppostgresql-it verify \
    -Dtest=NoSelectedUnitTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=RecoveryWorkloadLab \
    -Dpim.e08=true "-Dpim.e08.pilot=$pilot"
