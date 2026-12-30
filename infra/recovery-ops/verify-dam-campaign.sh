#!/usr/bin/env bash
# Disposable synthetic DAM campaign verification. No production endpoints are accepted.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
umask 077
lab=$(mktemp -d)
cleanup() {
    local id_file
    for id_file in "$lab/s3.id" "$lab/postgres.id"; do
        if [[ -s "$id_file" ]]; then
            docker stop "$(cat "$id_file")" >/dev/null 2>&1 || true
        fi
    done
    rm -rf "$lab"
}
trap cleanup EXIT

s3_image='chrislusf/seaweedfs@sha256:49312939c00c01e5ee6afbd7d728b18027821d3764c35a797a72acd4fdf3296a'
export PIM_DAM_S3_BUCKET=dam-campaign-lab PIM_DAM_S3_ACCESS=synthetic-dam
PIM_DAM_S3_SECRET=$(openssl rand -hex 24)
export PIM_DAM_S3_SECRET
setup_secret=$(openssl rand -hex 24)
cat >"$lab/s3.json" <<JSON
{"identities":[
  {"name":"setup","credentials":[{"accessKey":"synthetic-admin","secretKey":"$setup_secret"}],"actions":["Admin"]},
  {"name":"worker","credentials":[{"accessKey":"$PIM_DAM_S3_ACCESS","secretKey":"$PIM_DAM_S3_SECRET"}],
   "actions":["Read:$PIM_DAM_S3_BUCKET","Write:$PIM_DAM_S3_BUCKET","List:$PIM_DAM_S3_BUCKET"]}
]}
JSON

docker run --rm -d --cidfile "$lab/s3.id" -p 127.0.0.1::8333 -v "$lab/s3.json:/etc/lab-s3.json:ro" \
    "$s3_image" server -s3 -s3.config=/etc/lab-s3.json -ip=localhost -ip.bind=0.0.0.0 \
    -dir=/data -master.volumeSizeLimitMB=128 -volume.max=1 >/dev/null
PIM_DAM_S3_ENDPOINT="http://$(docker port "$(cat "$lab/s3.id")" 8333/tcp)"
export PIM_DAM_S3_ENDPOINT
bucket="$PIM_DAM_S3_ENDPOINT/$PIM_DAM_S3_BUCKET"
bucket_ready=false
for ((attempt=0; attempt<45; attempt++)); do
    if printf 'user = "synthetic-admin:%s"\n' "$setup_secret" |
        curl --disable --config - --silent --fail --noproxy '*' --max-time 2 \
          --aws-sigv4 aws:amz:us-east-1:s3 --request PUT "$bucket" >/dev/null; then
        bucket_ready=true
        break
    fi
    sleep 1
done
if [[ "$bucket_ready" != true ]]; then
    echo 'Private S3 bucket creation did not complete' >&2
    exit 1
fi
status=$(curl --disable --noproxy '*' --max-time 5 --silent --output /dev/null --write-out '%{http_code}' "$bucket")
if [[ "$status" != 403 ]]; then
    echo "Expected anonymous bucket listing to be denied, received HTTP $status" >&2
    exit 1
fi
echo "Private S3 bucket rejects anonymous listing: $status"

signed_request() {
    printf 'user = "%s:%s"\n' "$PIM_DAM_S3_ACCESS" "$PIM_DAM_S3_SECRET" |
        curl --disable --config - --silent --show-error --fail --noproxy '*' --max-time 10 \
          --aws-sigv4 aws:amz:us-east-1:s3 "$@"
}
# Confirm writable storage, including allocation by the filer, before running application tests.
probe="$bucket/startup-probe"
printf 'synthetic-campaign-storage-check' >"$lab/probe"
signed_request --request PUT --data-binary "@$lab/probe" "$probe" >/dev/null
signed_request --output "$lab/probe-read" "$probe"
cmp "$lab/probe" "$lab/probe-read"
signed_request --request DELETE "$probe" >/dev/null

export PIM_TEST_POSTGRES_USER=pim_user
PIM_TEST_POSTGRES_PASSWORD=$(openssl rand -hex 24)
export PIM_TEST_POSTGRES_PASSWORD
docker run --rm -d --cidfile "$lab/postgres.id" -p 127.0.0.1::5432 \
    -e "POSTGRES_USER=$PIM_TEST_POSTGRES_USER" -e "POSTGRES_PASSWORD=$PIM_TEST_POSTGRES_PASSWORD" postgres:16-alpine >/dev/null
pg_id=$(cat "$lab/postgres.id")
pg_ready=false
for ((attempt=0; attempt<45; attempt++)); do
    if docker exec "$pg_id" pg_isready -h 127.0.0.1 -U "$PIM_TEST_POSTGRES_USER" -d postgres >/dev/null; then
        pg_ready=true
        break
    fi
    sleep 1
done
if [[ "$pg_ready" != true ]]; then
    echo 'Synthetic PostgreSQL did not become ready' >&2
    exit 1
fi
PIM_TEST_POSTGRES_URL="jdbc:postgresql://$(docker port "$pg_id" 5432/tcp)/postgres"
export PIM_TEST_POSTGRES_URL
export JDK_JAVA_OPTIONS="${JDK_JAVA_OPTIONS:-} -Djava.awt.headless=true -Dnet.bytebuddy.experimental=true"

mvn -B -f backend-java/pom.xml -Ppostgresql-it clean verify \
    '-Dit.test=CampaignBinaryLabIT,CampaignAssetsLabIT,DamRightsLabIT,ReviewedLocalizationLabIT,ScopedPolicyAssessmentIT,RecoveryChannelInboxIT,BundleReconciliationIT,MerchandisingLabIT,ScheduledPublicationLabIT,ChannelPublicationLabIT,CommercialReadinessLabIT' "$@"
