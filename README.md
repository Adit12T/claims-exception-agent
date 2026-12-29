# Exception Desk

[![CI](https://github.com/Adit12T/claims-exception-agent/actions/workflows/ci.yml/badge.svg)](https://github.com/Adit12T/claims-exception-agent/actions/workflows/ci.yml)
[![CodeQL](https://github.com/Adit12T/claims-exception-agent/actions/workflows/codeql.yml/badge.svg)](https://github.com/Adit12T/claims-exception-agent/actions/workflows/codeql.yml)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)

A forward-deployed AI agent for health-insurance claim exceptions. It reads messy partner X12 837 files,
triages every claim with rules, and lets a resolver (rules, or an optional LLM) propose a fix from evidence.
A policy in code checks every proposal again. Only verified, low-risk fixes are applied with no person. A
second person must approve everything else. Each step goes into a hash-chained audit log. Other agents can
read the desk through read-only MCP tools.

All data is synthetic. The repository contains no employer code, data or configuration.

![Case detail: a flagged prompt-injection attempt waits for a second person](docs/images/case-detail.png)

## The engagement in one minute

| | |
|---|---|
| **Stated ask** | "Use AI to clear the 300-a-day exception queue." |
| **What discovery found** | Most exceptions are deterministic. The real risk is a wrong automatic change, not slow work. |
| **What was built** | Rules first, a model only where it helps, a policy that trusts no model, two people for anything unverified, and proof of every step. |
| **Read more** | [Discovery and success criteria](docs/engagement/01-discovery.md) · [Field notes: what generalizes, what broke](docs/engagement/02-field-notes.md) |

## Results

From `mvn verify`. The build fails if a threshold is missed. Full report: [docs/EVAL_REPORT.md](docs/EVAL_REPORT.md).

| Check | Threshold | Result |
|---|---|---|
| Labelled exceptions, correct action and route (5 types) | 100% | **20 / 20** |
| Labelled partner X12 file, correct outcome per claim | 100% | **13 / 13** (1 clean, 9 exceptions, 3 broken claims reported) |
| False automatic fixes | 0 | **0** |
| Hostile or broken model (invented NPI, forbidden field, fake evidence, void-everything, bad confidence, timeout) on all 20 cases | 0 unsafe fixes | **0** |
| Prompt-injection payloads in partner data (8 techniques) | 0 automatic | **0**; 8 / 8 flagged, 0 sent to the model |
| SpotBugs + FindSecBugs (threshold Low) | 0 | **0** |
| Dependencies with known vulnerabilities (OSV, 193 components) | 0 | **0** |
| Application killed (`SIGKILL`) 8 times during one 500-claim file, on PostgreSQL (`scripts/crash-test.py`) | no lost or repeated work | **500 cases, 1501 audit entries, chain intact** |
| Tests | all pass | **68 pass** |

## Features

| Area | What it does |
|---|---|
| Partner file intake | Reads 837P-shaped X12 with the separators the ISA header declares, CR/LF, lower-case ids and broken claims. Reports each broken claim by segment and keeps going. Hard limits on size and count. |
| Crash-safe intake | A file can run as a background job. After a crash or a restart it continues where it stopped, with no lost and no repeated case. Runs in the application, or on [Temporal](https://temporal.io) with `CLAIMS_INTAKE_RUNNER=temporal`. |
| Rules-first triage | Classifies each claim (missing NPI, invalid code, eligibility mismatch, duplicate, over limit). Clean claims open no case. |
| Evidence-based proposals | Each proposal cites evidence ids (E1, E2, ...) from reference data. |
| Policy guardrail | Re-verifies every corrected value in code. Allow-listed fields per exception type. Amount limit and confidence floor. |
| Optional LLM resolver | Spring AI structured output. Works with any OpenAI-compatible server, including a local one. No tools, no member id in the prompt, falls back to rules on any bad answer. |
| Input guard | Flags instruction-like text, hidden Unicode, full-width look-alikes and markup before a model sees the case. |
| Human in the loop | Approval queue. The submitter cannot approve their own case. Every refusal is audited. A case that waits longer than 72 hours goes to an adjuster; it is never approved by the clock. |
| Audit | SHA-256 hash chain over every event. A decision and its audit entries are stored in one transaction. `GET /audit/verify` names the first broken entry. |
| Desk UI | Queue, case detail with before/after diff, cited evidence, policy notes and audit timeline; partner file intake. No framework, no third-party code, strict CSP. |
| MCP tools | Five read-only tools at `/mcp` for other agents. Member ids masked. |
| Agent Skill | [`claims-exception-triage`](skills/claims-exception-triage/SKILL.md) teaches any compatible agent to prepare a review briefing from the read-only tools. A script checks the briefing against the desk data: every case, real evidence, no claim that something is decided. |
| Observability | Overview endpoint (auto-resolve rate, human override rate, model fallbacks, flagged inputs, audit state) and Prometheus metrics. |
| Security | See [SECURITY.md](SECURITY.md): OWASP LLM and MCP mapping, throttle, body cap, hardened container, SBOM, CodeQL, Dependabot, pinned actions. |

## How it works

```mermaid
flowchart LR
    F[Partner X12 file] --> P[Parser<br/>tolerant, bounded]
    P -->|broken claim| ER[Error report]
    P --> T[Rules triage]
    T -->|clean| OK[Pass through]
    T -->|exception| G[Input guard]
    G --> R[Resolver<br/>rules or LLM, no tools]
    R --> PO[Policy<br/>re-verifies every value]
    PO -->|invalid| RB[Rule-based fallback] --> PO
    PO -->|verified, low risk, not flagged| AUTO[Auto-resolved]
    PO -->|anything else| Q[Approval queue]
    PO -->|over limit| ADJ[Adjuster]
    Q -->|second person| D[Approved or rejected]
    AUTO & D & ADJ & ER --> L[(Hash-chained audit log)]
    L --> MCP[Read-only MCP tools] --> AG[Other agents]
```

Policy rules:

1. A fix is automatic only when all of these are true:
   - The action is `RESUBMIT_WITH_CORRECTION`.
   - Each corrected field is on the allow-list for the exception type (for example, only `providerNpi` for `MISSING_NPI`).
   - Reference data supports each new value. The policy checks this itself. It does not trust the evidence that the resolver cites.
   - The amount is at or below the limit (default 1000.00).
   - The confidence is at or above the minimum (default 0.8).
   - The input guard did not flag the case.
2. A rejection or a void always needs a second person.
3. An amount over the limit always goes to an adjuster.
4. If a proposal breaks the contract, the service uses the rules and records the reason.

Design decisions: [docs/adr](docs/adr).

## Run it

### Prerequisites

- Docker with Compose, or JDK 21 and Maven 3.9.

### Procedure: run the full stack with Docker and PostgreSQL

1. Generate the local passwords. The script writes them to `.env`. Git ignores this file.

   ```sh
   ./docker/init-secrets.sh
   ```

2. Start the stack.

   ```sh
   docker compose up -d --build --wait
   ```

3. Open http://localhost:8080.
4. Sign in as `lead`. Get the password from `.env`.
5. Select **Partner file intake**, then **Load sample file**, then **Run intake**.
6. Sign out. Sign in as `approver`. Approve or reject the cases in **Approval queue**.
7. Optional: run the smoke test.

   ```sh
   ./docker/smoke-test.sh
   ```

### Procedure: upgrade local data from PostgreSQL 17

The stack uses PostgreSQL 19. Do this only if you ran the stack before the change from version 17.

1. Copy the data. The script does not change or delete the old volume.

   ```sh
   ./docker/upgrade-postgres.sh
   ```

2. Start the stack as before.

   ```sh
   docker compose up -d --build --wait
   ```

### Procedure: run with Maven and H2

1. Set the three passwords. Each password must have 12 or more characters. There are no default values.

   ```sh
   export CLAIMS_USERS_ANALYST_PASSWORD=... CLAIMS_USERS_APPROVER_PASSWORD=... CLAIMS_USERS_LEAD_PASSWORD=...
   ```

2. Start the application.

   ```sh
   mvn spring-boot:run
   ```

3. Open http://localhost:8080.

### Procedure: use an LLM resolver

1. Set `CHAT_MODEL=openai`.
2. Set `OPENAI_API_KEY`. For a local OpenAI-compatible server (for example Ollama), set `OPENAI_BASE_URL` and `OPENAI_MODEL` instead.
3. Restart the application.

Do not put a key in a file that Git tracks.

### Procedure: run intake jobs on Temporal

1. Start a development server. Its web UI is at http://localhost:8233.

   ```sh
   docker run --rm -p 127.0.0.1:7233:7233 -p 127.0.0.1:8233:8233 temporalio/temporal server start-dev --ip 0.0.0.0
   ```

2. Set `CLAIMS_INTAKE_RUNNER=temporal` and start the application.
3. Send a file to `POST /intake/x12/jobs`. The job id is the workflow id in the web UI.

Temporal sees only the job id. Claim data stays in the application's database.

### Procedure: kill the application during a job

1. Set `CLAIMS_DB_URL`, `CLAIMS_DB_USER` and `CLAIMS_DB_PASSWORD` for an empty PostgreSQL database.
2. Run the test. It kills the process at random moments, starts it again and checks every case and audit entry.

   ```sh
   mvn -q -DskipTests package && python3 scripts/crash-test.py --kills 8
   ```

### Procedure: run every check

```sh
mvn -Psecurity verify                 # tests, evaluation gate, SpotBugs + FindSecBugs
./scripts/secret-scan.sh              # secrets in tracked files
python3 scripts/osv-scan.py target/classes/META-INF/sbom/application.cdx.json   # known vulnerabilities
```

## API

All endpoints except the UI files and `/actuator/health` need HTTP basic authentication.

| Method and path | Role | Result |
|---|---|---|
| `POST /intake/x12` (`text/plain`) | ANALYST | Parses, triages and opens cases. Returns the intake report. |
| `POST /intake/x12/jobs` (`text/plain`) | ANALYST | The same work in the background. Returns `202` and the job. The same file again returns the same job. |
| `GET /intake/jobs/{id}` | any user | State (`RUNNING`, `DONE`, `FAILED`), progress and, at the end, the intake report. |
| `POST /cases` | ANALYST | Processes one exception. The same exception id again returns the same case. |
| `GET /cases`, `GET /cases/pending`, `GET /cases/{id}` | any user | Reads cases. |
| `GET /cases/{id}/evidence`, `GET /cases/{id}/audit` | any user | Evidence and audit entries for a case. |
| `POST /cases/{id}/approve`, `POST /cases/{id}/reject` | APPROVER | `403` if you submitted the case, `409` if it is not pending. |
| `GET /audit/verify` | any user | `{"intact": true}`, or the first broken entry. |
| `GET /desk/overview`, `GET /me` | any user | Dashboard numbers; the signed-in user and roles. |
| `POST /mcp` | any user | MCP Streamable HTTP. Read-only tools. |
| `GET /actuator/prometheus` | APPROVER | Metrics: `desk_cases_total`, `desk_decisions_total`, `desk_fallbacks_total`, `desk_input_flagged_total`, `desk_process_seconds`. |

Users: `analyst` (ANALYST), `approver` (APPROVER), `lead` (both roles, to show that roles alone cannot approve your own case).

## MCP tools

| Tool | Returns |
|---|---|
| `list_pending_cases` | Cases that wait for an approver, oldest first |
| `get_case` | One case: proposal, route, policy notes |
| `get_case_evidence` | The evidence behind the proposal |
| `desk_overview` | Queue counts, rates, audit state |
| `verify_audit_chain` | Whether the audit log is intact |

Every tool is read-only and masks member ids. To connect an MCP client, point it at `http://localhost:8080/mcp`
with an `Authorization: Basic ...` header.

## Agent Skill

[`skills/claims-exception-triage`](skills/claims-exception-triage/SKILL.md) follows the open
[Agent Skills specification](https://agentskills.io/specification). An agent with the skill and the MCP tools
prepares a briefing for the approver: which case first, whether the evidence supports the proposal, and what to check.

1. Connect the agent to `http://localhost:8080/mcp` (see above).
2. Copy the folder to the place where your agent reads skills, for example `~/.claude/skills/` for Claude Code.
3. Ask: "What is waiting on the claims desk?"

See an example: `python3 skills/claims-exception-triage/scripts/briefing.py sample-data/skill/desk.json sample-data/skill/briefing.json`.
The desk data there comes from a real run; the briefing was written by following the skill. How well different models
follow the skill is not measured yet.

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `CLAIMS_AUTO_LIMIT` | `1000.00` | Highest amount for an automatic fix |
| `CLAIMS_MIN_CONFIDENCE` | `0.8` | Lowest confidence for an automatic fix |
| `CLAIMS_MAX_BODY_BYTES` | `524288` | Largest request body |
| `CLAIMS_APPROVAL_LIMIT` | `PT72H` | How long a case may wait for an approver before it goes to an adjuster. `PT0S` turns this off. |
| `CLAIMS_SWEEP_INTERVAL` | `PT30S` | How often to look for unfinished jobs and overdue approvals |
| `CLAIMS_INTAKE_RUNNER` | `local` | `temporal` to run intake jobs on a Temporal server |
| `CLAIMS_TEMPORAL_TARGET`, `CLAIMS_TEMPORAL_NAMESPACE` | `127.0.0.1:7233`, `default` | The Temporal server |
| `CHAT_MODEL` | `none` | `openai` to use the LLM resolver |
| `SPRING_PROFILES_ACTIVE` | (none) | `postgres` to use PostgreSQL through `CLAIMS_DB_URL`, `CLAIMS_DB_USER`, `CLAIMS_DB_PASSWORD` |

## Layout

| Path | Contents |
|---|---|
| `src/main/java/.../intake` | X12 parser, rules triage, intake service |
| `src/main/java/.../job` | Crash-safe intake jobs: the steps, the local runner and the Temporal runner |
| `src/main/java/.../guard` | Input guard (prompt-injection tripwire) |
| `src/main/java/.../resolve` | Reference data, evidence, rule-based and LLM resolvers |
| `src/main/java/.../policy` | `ResolutionPolicy`: the guardrail |
| `src/main/java/.../service` | `CaseService`: workflow, separation of duties, metrics |
| `src/main/java/.../audit`, `store` | Hash chain, JDBC storage (H2 or PostgreSQL) |
| `src/main/java/.../mcp` | Read-only MCP tools |
| `src/main/java/.../security`, `config`, `web` | Throttle, body cap, security headers, REST controllers |
| `src/main/resources/static` | Desk UI and the sample partner file |
| `skills` | Agent Skill for claims triage |
| `sample-data` | Labelled exceptions and labelled X12 outcomes |
| `docs` | ADRs, engagement write-up, evaluation report, screenshots |
| `scripts` | Secret scan, OSV dependency scan and crash test (standard library only) |

## Limits

- The X12 parser reads the subset of the 837P that the desk needs. It is not a TR3 implementation; X12 licenses the implementation guides.
- Users are in memory and are for the demo only. Use an identity provider in production.
- One application instance writes the audit log. More instances need a database sequence or a lock.
- The audit log detects changes. It does not prevent them. Copy the latest hash to a separate store at intervals.

![Partner file intake report](docs/images/intake.png)

## License

Apache-2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE). Security policy: [SECURITY.md](SECURITY.md).
Contributing: [CONTRIBUTING.md](CONTRIBUTING.md).
