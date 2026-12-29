# Security

## Report a vulnerability

Do not open a public issue for a vulnerability.

1. Go to the **Security** tab of this repository.
2. Select **Report a vulnerability**. This sends a private report to the owner.
3. If that button is not available, open an issue that asks for a private contact. Do not put details in the issue.

You get an answer within 7 days. Supported version: the latest commit on `main`.

## Scope and data

All data in this repository is synthetic. It contains no employer code, data or configuration, and no secrets.
Passwords are generated locally (`docker/init-secrets.sh`) into `.env`, which Git ignores.

## Threat model

| Asset | Threat | Main control |
|---|---|---|
| Claim outcomes (money, provider records) | A model, or text in a partner file, causes a wrong automatic change | The model has no tools and only proposes. `ResolutionPolicy` re-verifies every value against reference data. Rejections and voids always need a person. |
| Separation of duties | One person submits and approves the same change | `CaseService` refuses a decision by the submitter and records the refusal. |
| Audit trail | Someone edits or deletes log rows | SHA-256 hash chain. `GET /audit/verify` finds the first broken entry. |
| Audit trail | A crash stores a decision without its audit entry | One database transaction for both (ADR 0007). |
| Member data | A partner file stays in the job table, or reaches the Temporal server | The file text is removed when its job ends. Temporal gets only the job id. |
| Member data | Over-sharing to a model or to another agent | The model prompt has no member id. MCP results mask member ids. |
| Accounts | Password guessing | Throttle per user name and address (5 failures, 5-minute lock). Passwords have no defaults and need at least 12 characters. |
| Service | Very large or hostile input | Body cap (512 KiB), X12 limits (segments, claims, segment length), field length and control-character checks. |
| Browser users | XSS, clickjacking, CSRF | Strict CSP with no inline code, `textContent` only, `X-Frame-Options: DENY`, no ambient credentials (ADR 0006). |
| Supply chain | Vulnerable or malicious dependency or action | Few dependencies, all from Spring, Micrometer, Temporal, H2 and PostgreSQL. CycloneDX SBOM, OSV scan in CI, Dependabot, actions pinned to commit SHAs. No third-party front-end code. |

## Controls mapped to OWASP

### OWASP Top 10 for LLM Applications (2025)

| Risk | Control in this repository | Test |
|---|---|---|
| LLM01 Prompt injection | `InputGuard` flags instruction-like text, hidden Unicode (zero-width, bidi overrides), full-width look-alikes (NFKC) and markup. A flagged case never reaches the model and never resolves automatically. The system prompt states that input is data. | `RedTeamTest`, evaluation suite 4 |
| LLM02 Sensitive information disclosure | No member id in the model prompt. Member ids masked in MCP results. Errors return a reference id, never a stack trace. This includes errors from the MCP library, which sends one by default (`McpErrorConfig`). | `LlmResolverTest`, `DeskToolsTest` |
| LLM05 Improper output handling | Structured output only. The policy checks action, fields, evidence ids, confidence range and each value. A broken answer falls back to the rules. | `ResolutionPolicyTest`, evaluation suite 3 |
| LLM06 Excessive agency | The model has no tools. MCP tools are read-only. Only a person in the approver role can change a case. | `DeskToolsTest`, `ApiTest` |
| LLM10 Unbounded consumption | Body cap, X12 limits, list limit capped at 200, model optional and called once per case. | `ApiTest`, `X12ClaimParserTest` |

### OWASP MCP Top 10 (2025, beta)

| Risk | Control |
|---|---|
| MCP03 Tool poisoning | The server defines its own five tools in code; it loads no tool descriptions from outside. A test fails if a tool is not read-only. |
| MCP08 Lack of audit and telemetry | Every case event is in the hash-chained audit log. Micrometer metrics at `/actuator/prometheus` (approver role). |
| MCP10 Context injection and over-sharing | Member ids masked; free-text decision notes are not returned to agents. |

## CSRF

CSRF protection is off on purpose. See ADR 0006: the API sets no cookies and sends no `WWW-Authenticate`
challenge, so a browser holds no credentials that a cross-site request could use. `ApiTest` checks this.

## How the security was checked

| Check | How to run it | Result at the time of the last release |
|---|---|---|
| Unit, HTTP, MCP, crash and red-team tests (68) | `mvn verify` | All pass |
| Evaluation gate | `mvn verify` (writes `target/eval-report.md`) | 0 false automatic fixes, 0 successful attacks |
| Static analysis: SpotBugs + FindSecBugs, threshold Low | `mvn -Psecurity verify` | 0 findings. Each exclusion in `spotbugs-exclude.xml` says why it is safe. |
| Dependency vulnerabilities: every SBOM component against OSV | `mvn -q -DskipTests package && python3 scripts/osv-scan.py target/classes/META-INF/sbom/application.cdx.json` | 193 components, 0 known vulnerabilities |
| Secret scan of tracked files | `./scripts/secret-scan.sh` | 0 findings |
| CodeQL (Java and JavaScript, security-extended) | GitHub Actions, `codeql.yml` | Runs on each pull request |
| Container | `docker compose up` | Non-root user (uid 10001), read-only root file system, no capabilities, no privilege escalation, port bound to localhost |
| Manual probes | See below | Pass |

Manual probes against a running instance: stored XSS in a provider name (inert in the UI, and the case is
flagged), path traversal in a case id, SQL injection in a case id (parameterised queries), unknown actuator
endpoints (`env`, `heapdump`: 404), H2 console (404), malformed JSON and enum values (400, no detail leak),
form posts to the API (415), CORS preflight from another origin (no CORS headers), password guessing (429).

## Known limits

- Demo users are in memory. Use the client's identity provider (OIDC) in production.
- The audit chain detects changes; it does not prevent them. Anchor the latest hash in a separate store.
- The input guard is a tripwire, not a complete defence. The main control is that no model output is applied
  without verification.
- The throttle keys on the socket address. Behind a proxy, set `server.forward-headers-strategy` with care.
