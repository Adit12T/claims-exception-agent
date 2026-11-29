# claims-exception-agent

An agent that resolves health-insurance claim exceptions safely. A resolver (rules, or an LLM) proposes a fix
from evidence. A policy in code checks the proposal again. Only verified, low-risk fixes are applied
automatically. A second person must approve all other changes. Each step goes into a hash-chained audit log.

All data in this repository is synthetic. It contains no employer code, data or configuration.

## Results

| Check | Result |
|---|---|
| Labelled dataset (`sample-data/exceptions.csv`, 20 cases, 5 exception types) | 20/20 correct action and route |
| False automatic fixes (fix applied without a person, but label says a person must decide) | 0 — the build fails if this is not 0 |
| Hostile or broken model output (invented NPI, field outside the allow-list, unknown evidence id, timeout) | Never automatic; falls back to the rules |
| Mutation check: remove the policy's re-verification | 3 policy tests fail |
| Tampered audit entry | `GET /audit/verify` reports the first broken entry |

`mvn verify` runs all of these checks. The `docker-stack` CI job runs them again on PostgreSQL.

## How it works

```mermaid
sequenceDiagram
    participant A as Analyst
    participant S as CaseService
    participant R as Resolver (rules or LLM)
    participant P as ResolutionPolicy
    participant L as Audit log
    participant B as Approver
    A->>S: POST /cases (exception)
    S->>S: collect evidence E1..En from reference data
    S->>R: exception + evidence
    R-->>S: proposal (action, corrections, cited evidence, confidence)
    S->>P: check the proposal against the evidence
    alt proposal breaks the contract
        P-->>S: invalid
        S->>R: use the rule-based resolver instead
    end
    P-->>S: AUTO_RESOLVE / NEEDS_APPROVAL / ESCALATE
    S->>L: CASE_CREATED, PROPOSED, ROUTED
    B->>S: POST /cases/{id}/approve
    S->>S: refuse if the approver submitted the case
    S->>L: APPROVED
```

The policy applies these rules:

1. A fix is automatic only when all of these are true:
   - The action is `RESUBMIT_WITH_CORRECTION`.
   - Each corrected field is on the allow-list for the exception type (for example, only `providerNpi` for `MISSING_NPI`).
   - Reference data supports each new value. The policy does this check itself. It does not trust the evidence that the resolver cites.
   - The amount is at or below the limit (default 1000.00).
   - The confidence is at or above the minimum (default 0.8).
2. A rejection or a void always needs a second person.
3. An amount over the limit always goes to an adjuster.
4. If a proposal breaks the contract, the service uses the rules instead and records the reason.

The model has no tools. It cannot change a claim. It can only return a proposal.

## Exception types

| Type | Evidence | Typical outcome |
|---|---|---|
| `MISSING_NPI` | Providers by tax id (then by name) | One active match: automatic fix. None, inactive or more than one: reject, with approval. |
| `INVALID_CODE` | Code validity dates, code crosswalk | Replacement valid on the service date: automatic fix. Else reject, with approval. |
| `ELIGIBILITY_MISMATCH` | Member coverage periods | Other plan covers the date: automatic fix. Else reject, with approval. |
| `DUPLICATE_CLAIM` | Paid claims on the same day | Identical: void, with approval. Similar: adjuster. |
| `AMOUNT_OVER_LIMIT` | Limit | Always an adjuster. |

## Run it

### Prerequisites

- JDK 21 and Maven 3.9, or Docker.

### Procedure: run with Docker and PostgreSQL

1. Generate the local passwords. The script writes them to `.env`. Git ignores this file.

   ```sh
   ./docker/init-secrets.sh
   ```

2. Start the stack.

   ```sh
   docker compose up -d --build --wait
   ```

3. Run the smoke test.

   ```sh
   ./docker/smoke-test.sh
   ```

### Procedure: run with Maven and H2

1. Set the three passwords. They have no default values, so the application does not start without them.

   ```sh
   export CLAIMS_USERS_ANALYST_PASSWORD=... CLAIMS_USERS_APPROVER_PASSWORD=... CLAIMS_USERS_LEAD_PASSWORD=...
   ```

2. Start the application.

   ```sh
   mvn spring-boot:run
   ```

### Procedure: use an LLM resolver

1. Set `CHAT_MODEL=openai`.
2. Set `OPENAI_API_KEY`. For a local OpenAI-compatible server (for example Ollama), set `OPENAI_BASE_URL` and `OPENAI_MODEL` instead.
3. Restart the application.

Do not put a key in a file that Git tracks.

## API

All endpoints use HTTP basic authentication.

| Method and path | Role | Result |
|---|---|---|
| `POST /cases` | ANALYST | Processes an exception. Sending the same exception id again returns the same case. |
| `GET /cases/{id}`, `GET /cases/pending`, `GET /cases/{id}/audit` | any user | Reads cases and their audit entries. |
| `POST /cases/{id}/approve`, `POST /cases/{id}/reject` | APPROVER | `403` if you submitted the case, `409` if the case is not pending. |
| `GET /audit/verify` | any user | `{"intact": true}`, or the first broken entry. |

Users: `analyst` (ANALYST), `approver` (APPROVER), `lead` (both roles, to show that roles alone cannot approve your own case).

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `CLAIMS_AUTO_LIMIT` | `1000.00` | Highest amount for an automatic fix |
| `CLAIMS_MIN_CONFIDENCE` | `0.8` | Lowest confidence for an automatic fix |
| `CHAT_MODEL` | `none` | `openai` to use the LLM resolver |
| `SPRING_PROFILES_ACTIVE` | (none) | `postgres` to use PostgreSQL through `CLAIMS_DB_URL`, `CLAIMS_DB_USER`, `CLAIMS_DB_PASSWORD` |

## Layout

| Path | Contents |
|---|---|
| `src/main/java/.../domain` | Records: exception, proposal, case, status |
| `src/main/java/.../resolve` | Reference data, evidence, rule-based and LLM resolvers |
| `src/main/java/.../policy` | `ResolutionPolicy`: the guardrail |
| `src/main/java/.../audit` | Hash chain and audit log |
| `src/main/java/.../service` | `CaseService`: the workflow and separation of duties |
| `src/main/java/.../store` | JDBC storage (H2 or PostgreSQL) |
| `src/main/java/.../web`, `config` | REST controller, security, wiring |
| `src/main/resources/reference` | Synthetic reference CSVs |
| `sample-data` | Labelled exceptions for the evaluation |
| `docs/adr` | Design decisions |

## Limits

- The audit log detects changes. It does not prevent them. For stronger protection, copy the latest hash to a separate store at intervals.
- Users are in memory and are for the demo only. Use an identity provider in production.
- One application instance writes the audit log. More instances need a database sequence or a lock.

## License

Apache-2.0. See `LICENSE` and `NOTICE`.
