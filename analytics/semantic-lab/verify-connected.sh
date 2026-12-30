#!/usr/bin/env bash
# The caller provides the approved disposable PostgreSQL 16 credentials.
set -euo pipefail
: "${PIM_TEST_POSTGRES_URL:?Set disposable PostgreSQL 16 URL}"
: "${PIM_TEST_POSTGRES_USER:?Set disposable PostgreSQL user}"
: "${PIM_TEST_POSTGRES_PASSWORD:?Set disposable PostgreSQL password}"
root=$(cd -- "$(dirname -- "$0")/../.." && pwd)
export SEM_LAB_ROOT="$root"
export SEM_LAB_AGENT_CHECKOUT
SEM_LAB_AGENT_CHECKOUT=$(cd -- "${1:?Pass the pinned Spring AI checkout path}" && pwd)
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
cat > "$work/agent.sh" <<'SCRIPT'
#!/usr/bin/env bash
set -euo pipefail
cd -- "$SEM_LAB_ROOT"
if [[ -n ${PIM_ANALYTICS_LAB_URL:-} ]]; then
    node analytics/semantic-lab/governed-loopback.test.mjs
fi
PIM_ANALYTICS_ENGINE_TEST=SemanticGoldEngineIT bash analytics/agent-lab/spring-ai/verify.sh "$SEM_LAB_AGENT_CHECKOUT"
SCRIPT
cd -- "$root"
mvn -B -o -Daether.syncContext.named.factory=noop -f backend-java/pom.xml -Ppostgresql-it verify \
  '-Dit.test=PimProposalSubmissionIT#savesOnlyAnAuthorizedTypedProposalAndReplaysItsExactReceiptAfterRestart+governedJourneyDeliversAndRecoversTheCommittedEffects' \
  -Dtest=NoSelectedUnitTest -Dsurefire.failIfNoSpecifiedTests=false \
  "-Dpim.analytics.semanticProposal=$root/analytics/semantic-lab/native-proposal.test.mjs" \
  "-Dpim.analytics.script=$root/analytics/forecast-lab/rebuild.mjs" \
  "-Dpim.analytics.gold=$root/analytics/forecast-lab/gold.mjs" \
  -Dpim.analytics.semanticStale=true \
  "-Dpim.analytics.external=$work/agent.sh" "-Dpim.analytics.semanticExecutor=$work/agent.sh"
