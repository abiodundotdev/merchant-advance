# merchant-advance

A **merchant cash advance microservice** in Java 21 and Spring Boot 3. It sizes and funds working-capital advances for merchants from their card sales history. It then collects repayment automatically as a fixed share (the *holdback*) of every settled card sale, consumed from **Kafka**, until the advance is repaid.

There are no fixed instalments: a slow week repays less and a busy week repays more. That suits merchants with uneven income, and it is how revenue-based financing works.

## How an advance works

```mermaid
sequenceDiagram
    participant A as Acquiring platform
    participant K as Kafka
    participant S as merchant-advance
    participant DB as PostgreSQL

    Note over S: POST /advances: size the offer from 90+ days of sales, fund it
    A->>K: SaleSettled (key = merchant id) on card.sales-settled
    K->>S: consume
    S->>DB: lock the merchant's active advance (SELECT ... FOR UPDATE)
    S->>DB: one transaction: collect holdback x sale, remittance row, outbox event
    S-->>K: commit offset
    S->>K: AdvanceFunded / RemittanceCollected / AdvanceRepaid on advance.events
```

## Pricing

| Rule | Default |
|---|---|
| History needed | at least 90 days, with sales on at least 60% of them |
| Maximum advance | 1x average monthly card sales, capped at 20,000,000, rounded down to a thousand |
| Price | factor rate 1.12: the merchant repays 1.12x the advance, a fixed fee rather than interest |
| Holdback | chosen so the advance repays in about 120 days at average sales, kept between 5% and 20% |

`OfferCalculator` is a pure function (no database), so pricing rules are easy to test and change. Every rule is configuration (`advance.pricing.*`).

**Performance monitoring.** Each advance reports what a straight-line repayment would have collected by now. After the first 30 days, collections below 60% of that pace mark the merchant `BEHIND` for review, and above 120% `AHEAD`.

## Kafka

| Topic | Direction | Key | Events |
|---|---|---|---|
| `card.sales-settled` | consumed | merchant id | `SaleSettled` from the acquiring platform |
| `advance.events` | produced (outbox) | merchant id | `AdvanceFunded`, `RemittanceCollected`, `AdvanceRepaid` |
| `card.sales-settled.DLT` | produced on failure | merchant id | messages that could not be processed |

**Consumer guarantees.**
- Offsets are committed per record (`ack-mode: record`), after the database transaction, so a crash means redelivery, never loss.
- Each remittance stores the sale's event id under a unique constraint, so a redelivered sale collects nothing twice.
- Transient failures are retried with exponential back-off. Unreadable JSON and events missing required fields skip the retries and go to the dead-letter topic, so one bad message never blocks a partition.
- A sale for a merchant with no active advance, or in another currency, is a normal outcome and is committed.

**Producer guarantees.** Events are written to an outbox table in the same transaction as the change and published in order by a relay. The producer uses `acks=all` and idempotence, and puts an `event-id` header on every message for consumer de-duplication.

## Concurrency control

| Race | Protection |
|---|---|
| Several consumer threads apply sales for one merchant at once and together collect more than is owed | **Mutual exclusion per merchant:** the active advance is loaded with `SELECT ... FOR UPDATE` (`PESSIMISTIC_WRITE`), so one merchant's sales are applied one at a time while different merchants run in parallel. |
| Two funding requests for one merchant at once | A unique index on `active_merchant` (set while active, cleared when repaid) lets the database allow only one active advance per merchant, whatever the timing. |
| A redelivered sale | Unique `sale_event_id` on remittances. |
| Over-collection by a bug | `check (collected <= total_repayable)` in the schema. |

`ConcurrencyTest` proves both: 40 parallel sales that would collect 200,000 stop at exactly 112,000 owed, and 8 parallel funding requests create exactly one advance.

## API

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/offers` | Quote an offer from daily sales history (nothing is saved) |
| `POST` | `/advances` | Fund an advance |
| `GET` | `/advances/{id}` | Balance, remaining, expected-by-now and pace |
| `GET` | `/advances/{id}/remittances` | Every collection with its sale |

```bash
curl -X POST localhost:8080/offers -H 'Content-Type: application/json' \
  -d '{"dailySales":[52000,48000,61000, ... 90+ values ...],"requestedAmount":1000000}'
```

## Observability

| Signal | How |
|---|---|
| Traces | OpenTelemetry, exported over OTLP to the collector and on to Jaeger. Micrometer Tracing bridges Spring to OpenTelemetry, and Spring Kafka observation puts the trace context in Kafka headers, so one trace follows a request from HTTP through the outbox to the consumer. |
| Metrics | Micrometer: HTTP latency histograms, JVM, connection pool, Kafka client and the business counters listed above, scraped by Prometheus at `/actuator/prometheus`. |
| Logs | Structured JSON (Elastic Common Schema) with `traceId` and `spanId` on every line. |
| Health | Actuator liveness and readiness groups, used by the Kubernetes probes. |

## Production readiness

- **Graceful shutdown:** in-flight requests and messages finish before the process stops; consumers commit and leave the group cleanly.
- **Containers:** multi-stage Dockerfile, non-root user, read-only root filesystem, all Linux capabilities dropped.
- **Kubernetes:** Deployment with liveness and readiness probes, resource requests and limits, a PodDisruptionBudget, and a HorizontalPodAutoscaler (`deploy/k8s`).
- **Configuration:** everything environment-specific comes from environment variables or a Secret; nothing sensitive is committed.
- **Database migrations:** Flyway, versioned SQL in `src/main/resources/db/migration`; Hibernate only validates.
- **CI:** build and test on every push and pull request, Docker image build, CodeQL code scanning, and Dependabot for dependency, Action and base-image updates.
- **Repository hygiene:** `SECURITY.md`, `CHANGELOG.md`, `Makefile`, `.editorconfig`, `.dockerignore`, MIT licence.

## Run it

```bash
make up        # or: docker compose up --build
```

| Service | Address |
|---|---|
| This service | http://localhost:8080 (OpenAPI UI at `/swagger-ui.html`) |
| Kafka (from the host) | localhost:9094 |
| Kafka UI | http://localhost:8090 |
| Jaeger (traces) | http://localhost:16686 |
| Prometheus (metrics) | http://localhost:9090 |

Compose also starts PostgreSQL where the service needs it, creates the Kafka topics with 6 partitions each, and runs an OpenTelemetry collector.

```bash
./gradlew build   # compile and run all tests
```

## Tests

- **Domain (`AdvanceDomainTest`):** offer capped at a month of sales, holdback raised or capped to the policy band, short or irregular history declined, holdback stopping exactly at the total, pace flags.
- **Flow (`AdvanceFlowTest`, Spring Boot test with H2 in PostgreSQL mode and the real Flyway migrations):** sales events repaying an advance with redelivery ignored, one active advance per merchant, unknown merchants ignored, poison messages rejected, quotes without funding.
- **Concurrency (`ConcurrencyTest`):** the two races above, and events published keyed by merchant.

## Layout

```
src/main/java/.../domain   Advance, Remittance, OfferCalculator, PricingPolicy
src/main/java/.../sales    Kafka consumer, error handling, AdvanceService
src/main/java/.../outbox   outbox entity, writer and Kafka relay
src/main/java/.../api      REST controller, problem details
deploy/                    Kubernetes manifests and observability config
```

## Licence

MIT
