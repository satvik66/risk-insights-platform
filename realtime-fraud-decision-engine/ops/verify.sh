#!/usr/bin/env bash
set -euo pipefail
python3 -m zipfile -c target/lab.zip cloud/handler.py src/main/resources/static/index.html
python3 -m zipfile -t target/lab.zip
python3 -m compileall -q cloud
python3 ops/cloud_test.py
docker run --name cassandra-ci -d -p 127.0.0.1:9042:9042 -e MAX_HEAP_SIZE=768M -e HEAP_NEWSIZE=128M cassandra:5.0.5
trap 'if [[ -n "${app:-}" ]]; then kill "$app" || true; fi; docker rm -f cassandra-ci' EXIT
for i in {1..60}; do
  if docker exec cassandra-ci cqlsh -e 'SHOW VERSION'; then break; fi
  sleep 3
done
docker exec cassandra-ci cqlsh -e 'SHOW VERSION'
CASSANDRA_HOST=127.0.0.1 java -jar target/engine.jar &
app=$!
curl -fsS --retry 30 --retry-delay 2 --retry-all-errors http://127.0.0.1:8080/recent/demo
python3 ops/contract.py
