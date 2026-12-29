# Load test results

## Local HTTP service

The load generator submitted **360,000 synthetic requests** across three runs. It checked each response for the correct transaction ID and decision. The recorded decision counts also matched the two SQLite database files. Click each backend for the raw measurements.

| Backend | Requests | Clients | Seconds | Requests/s | p50 ms | p95 ms | p99 ms | Failures |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| [SQLite](reports/http-load.json) | 100,000 | 64 | 48.04 | 2081.58 | 17.78 | 97.19 | 149.57 | 0 |
| [SQLite](reports/http-stress.json) | 250,000 | 128 | 140.712 | 1776.68 | 63.97 | 182.56 | 273.7 | 0 |
| [Cassandra](reports/cassandra-load.json) | 10,000 | 16 | 67.285 | 148.62 | 72.88 | 291.38 | 473.07 | 0 |

Each run used one Java 21 Spring Boot process and a local Python 3.12 client with aiohttp 3.14.5 on a shared Linux development host. The Cassandra run used Apache Cassandra 5.0.5, one node, replication factor one. Other tasks shared this host, including a partial overlap between Cassandra and SQLite tests. Client counts and cache state varied. These runs do not isolate database performance.

The closed-loop client keeps one outstanding request per worker. It uses 16 synthetic tenants, unique transaction IDs, 90% ALLOW, 7% REVIEW and 3% DECLINE. It includes startup effects after a short contract check. Reported latency covers HTTP submission through decoding the response. Reusing a phone token with the same account keeps the counts predictable. Distinct-account reuse, bursts, late arrivals and retry conflicts are checked separately by [the contract test](ops/contract.py).

Run each command against a **fresh local test ledger**, with the service started as described in the README. These commands write synthetic history to that service. The script targets loopback only.

```sh
python3 -m pip install aiohttp==3.14.5
python3 ops/contract.py
# SQLite runs
python3 ops/load.py --requests 100000 --clients 64
python3 ops/load.py --requests 250000 --clients 128
# Restart with the Cassandra backend for this run
python3 ops/load.py --requests 10000 --clients 16
```

## Offline volume and limitations

The packaged JAR replayed 6,362,620 PaySim records with a 256 MB maximum Java heap. Its output matched [the original report](reports/paysim.csv). This measures an offline scoring path with no HTTP, Kafka or database overhead.

These are single-host results. The synchronized scorer serializes updates, so requests queue under contention. The Cassandra backend can make several sequential network round trips per event. The tests do not establish multi-node capacity, resilience under failover, sustained production throughput, a service-level objective or AWS performance. The private Lambda was excluded to avoid consuming its allowance. Production sizing requires a representative arrival rate, tenant skew, latency objective and a dedicated test cluster.
