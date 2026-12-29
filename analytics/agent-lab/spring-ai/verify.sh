#!/usr/bin/env bash
set -euo pipefail
fixture=$(cd -- "$(dirname -- "$0")/.." && pwd)
checkout=$1
pin=ac0894ce2caeed5869f736e5686ab84b31c5caaf
sandbox=$(mktemp -d)
trap 'rm -rf -- "$sandbox"' EXIT
git -C "$checkout" archive "$pin" | tar -x -C "$sandbox"
target="$sandbox/src/test/java/com/springagentic/springaiagent/adapters/tools"
cp "$fixture/spring-ai/"*.java "$target/"
mvn -o -B -Daether.syncContext.named.factory=rwlock-local -f "$sandbox/pom.xml" \
  -DargLine=-Dnet.bytebuddy.experimental=true "-Dpim.analytics.fixture=$fixture" \
  "-Dtest=${PIM_ANALYTICS_ENGINE_TEST:-AnalyticalEngineIT}" test
