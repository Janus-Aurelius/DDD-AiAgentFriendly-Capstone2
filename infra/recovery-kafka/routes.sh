#!/usr/bin/env bash
set -euo pipefail

topic=catalog.recovery.facts.v1
projection_group=pim-recovery-channel-v1
fixture_group=pim-recovery-audit-fixture-v1
bronze_group=pim-recovery-bronze-lab-v1
bootstrap=kafka:9092
bin=/opt/kafka/bin
config=$(mktemp)
trap 'rm -f "$config"' EXIT

cat >"$config" <<'PROPERTIES'
security.protocol=SASL_PLAINTEXT
sasl.mechanism=PLAIN
sasl.jaas.config=org.apache.kafka.common.security.plain.PlainLoginModule required username="admin" password="disposable-admin";
default.api.timeout.ms=5000
request.timeout.ms=4000
PROPERTIES

topics() { "$bin/kafka-topics.sh" --bootstrap-server "$bootstrap" --command-config "$config" "$@"; }
acls() { "$bin/kafka-acls.sh" --bootstrap-server "$bootstrap" --command-config "$config" "$@"; }

case "${1:-}" in
  provision)
    topics --create --if-not-exists --topic "$topic" --partitions 3 --replication-factor 1
    acls --add --allow-principal User:relay --operation Write --topic "$topic"
    acls --add --allow-principal User:projection --consumer --topic "$topic" --group "$projection_group"
    acls --add --allow-principal User:audit_fixture --consumer --topic "$topic" --group "$fixture_group"
    ;;
  provision-bronze)
    acls --add --allow-principal User:bronze --consumer --topic "$topic" --group "$bronze_group"
    ;;
  check|check-bronze) ;;
  *) echo "Usage: routes.sh provision|check|provision-bronze|check-bronze" >&2; exit 2 ;;
esac

description=$(topics --describe --topic "$topic")
if ! [[ "$description" =~ PartitionCount:[[:space:]]*3[[:space:]]+ReplicationFactor:[[:space:]]*1 ]] ||
   [[ $(awk '/Partition:.*Leader:/ && $0 !~ /Leader:[[:space:]]*-1/ {count++} END {print count+0}' <<< "$description") != 3 ]]; then
  echo "Invalid recovery topic topology or missing partition leader" >&2
  exit 1
fi

bindings=$(acls --list)
require_acl() {
  local type=$1 name=$2 principal=$3 operation=$4
  if ! awk -v resource="resourceType=$type, name=$name, patternType=LITERAL" \
      -v binding="principal=User:$principal, host=*, operation=$operation, permissionType=ALLOW" '
        /ResourcePattern/ { matching = index($0, resource) }
        matching && index($0, binding) { found = 1 }
        END { exit !found }
      ' <<< "$bindings"; then
    echo "Missing $operation ACL for $principal on $type $name" >&2
    exit 1
  fi
}

require_acl TOPIC "$topic" relay WRITE
require_acl TOPIC "$topic" projection READ
require_acl TOPIC "$topic" audit_fixture READ
require_acl GROUP "$projection_group" projection READ
require_acl GROUP "$fixture_group" audit_fixture READ

case "$1" in
  provision-bronze|check-bronze)
    require_acl TOPIC "$topic" bronze READ
    require_acl GROUP "$bronze_group" bronze READ
    ;;
esac
