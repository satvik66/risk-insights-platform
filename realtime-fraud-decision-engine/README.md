# Real-time fraud decision engine

A Java 21 and Spring Boot service that explains why it would allow, review or decline a payment. Send JSON over HTTP or Kafka, inspect the decision ledger, then replay 6.36 million PaySim events through the same scoring function.

**What the benchmark revealed** · A simple full-balance rule found all 8,018 fraud cases the combined policy detected. Adding a high-value and recipient-burst combination generated 195 extra alerts, all false positives. On this simulation I would keep those two signals for context and remove their ability to trigger review together. The repository preserves the evaluated v1 policy so you can reproduce the comparison.

## Private AWS demo

[Run the IAM-protected Lambda and DynamoDB version](AWS.md) with the same dashboard. The Java service below supports Kafka and full offline evaluation.

## Run the decision lab

From this folder with JDK 21 and Maven 3.9 or later:

```sh
mvn clean package
java -jar target/engine.jar
```

Open [localhost:8080](http://localhost:8080). Try a routine payment, a high-value account drain and three accounts using one synthetic phone token. The table shows the last 20 decisions for the lab tenant.

Or use Docker:

```sh
docker build -t fraud-lab .
docker run --rm -p 127.0.0.1:8080:8080 fraud-lab
```

To try the API from a second terminal:

```sh
curl -H 'Content-Type: application/json' --data-binary @example.json http://localhost:8080/decisions
curl http://localhost:8080/recent/demo
```

Expected on a fresh ledger:

```json
{"id":"tx-42","action":"DECLINE","score":85,"reasons":["FULL_BALANCE","HIGH_VALUE"],"recipientAttempts1h":1,"phoneAccounts30d":1,"version":"v1"}
```

## How a decision works

```mermaid
flowchart TD
  A[REST or decision lab] --> L[Transactional ledger]
  K[Kafka transactions] --> W[Consumer]
  W --> L
  W --> R[Kafka rejected]
  L <--> S[(SQLite)]
  L --> P[Policy v1]
  P --> D[Persist result and return]
  D --> H[HTTP response or Kafka decisions]
  B[PaySim offline replay] --> P
```

A single writer checks the tenant and event ID, reads indexed history, runs the policy and commits the event with its explanation. Exact retries return the saved result. Reusing an ID with different data yields HTTP 409. Input amounts use integer cents and timeSec uses Unix seconds. Only synthetic tokens belong in phoneToken. Omit that field when unavailable.

| Signal | Points | Condition |
|---|---:|---|
| FULL_BALANCE | 60 | Positive transfer or cash-out equals the starting balance |
| HIGH_VALUE | 25 | Transfer or cash-out of at least 1,000,000 currency units |
| RECIPIENT_BURST | 40 | At least eight attempts to one recipient in an hour |
| SHARED_PHONE | 50 | At least three distinct accounts per phone token in 30 days |

Scores cap at 100. Review begins at 50 and decline at 80. These are illustrative points, not probabilities. Each window excludes its lower boundary, includes the current attempt and ignores future events. Late arrivals do not rewrite earlier decisions. Tenant filters separate feature counts but provide no user authentication.

## Reproduce the evaluation

Python 3.9+ downloads the [pinned CSV](https://huggingface.co/datasets/kohdified/synthetic-financial-data/blob/835d36a4506e938c34d66566bae18d887d2510f5/paysim.csv) and checks its SHA-256. Allow about 500 MB of disk space. The following path needs only Python and a JDK.

```sh
python3 download.py
mkdir -p target/replay
javac -d target/replay src/main/java/engine/Policy.java src/main/java/engine/Replay.java
java -Xmx256m -cp target/replay engine.Replay data/paysim.csv > target/result.csv
diff reports/paysim.csv target/result.csv
```

| Policy v1 | Legitimate | Fraud |
|---|---:|---:|
| Allow | 6,354,212 | 195 |
| Review | 195 | 5,462 |
| Decline | 0 | 2,556 |

Counting review and decline as alerts yields **97.63% precision and 97.63% recall** over 6,362,620 rows. Only 2,556 fraud cases received a decline. The full-balance rule by itself flagged 8,018 events with zero false positives. This strong simulator pattern limits generalization. This is a descriptive replay on a single synthetic dataset, with no held-out production evaluation.

Replay reads one row at a time in source order. Because PaySim timestamps have hourly resolution, recipient counts reset at each new step. The replay never reads post-transaction balances or the built-in flag for scoring. It checks the fraud label only after deciding. PaySim has no phone tokens, so the phone rule is tested separately in JUnit and the lab. Replay bypasses SQLite, HTTP and Kafka and measures policy outcomes only.

**Data credit** · Edgar A. Lopez-Rojas, Ahmad Elmir and Stefan Axelsson, *PaySim: A financial mobile money simulator for fraud detection*, 2016. [Original dataset](https://www.kaggle.com/datasets/ealaxi/paysim1) · [Mirror](https://huggingface.co/datasets/kohdified/synthetic-financial-data) · [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). The aggregate CSV in reports is derived from PaySim and shared under the same terms. No source transactions are committed.

## Kafka integration

Use a local Kafka broker with single-partition topics named transactions, decisions and rejected. With Apache Kafka 3.9.1 and automatic topic creation enabled:

```sh
KAFKA_BOOTSTRAP=localhost:9092 java -jar target/engine.jar
# In another shell, with Kafka's bin directory on PATH
(cat example.json example.json; echo '{}') | kafka-console-producer.sh --bootstrap-server localhost:9092 --topic transactions
kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic decisions --from-beginning --max-messages 2 --property print.key=true
kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic rejected --from-beginning --max-messages 1
```

The consumer waits for output acknowledgments before committing offsets. Expect two identical decisions with one ledger row, plus INVALID_EVENT for the malformed input. Downstream consumers must deduplicate by tenant:id. A crash between publish and commit can repeat an output. Rejections contain a partition/offset key and reason without the original payload.

## Operational limits

This is an independent portfolio demo using synthetic data. SQLite defaults to engine.db in the working directory. Set LEDGER_PATH to change it. The Docker example discards state on removal. The service serializes writes, retains history indefinitely and assumes one replica. A distributed deployment would require coordinated feature state, retention, authenticated tenant identities and load tests. Keep the API local or use the [private AWS deployment guide](AWS.md).
