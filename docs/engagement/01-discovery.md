# Engagement write-up: Northgate Brokerage claims exceptions

> The client, the people and every number in this file are fictional. The scenario is a design exercise for
> this portfolio project. It is not a record of work for any employer or customer.

## The ask (as stated)

"Our operations team clears about 300 claim exceptions a day by hand. Use AI to clear the queue."

## What discovery found

| Observation | Consequence for the design |
|---|---|
| The exceptions arrive in partner X12 837 files with messy formatting: CR/LF between segments, lower-case segment ids, separators declared in the ISA header, broken claims mixed with good ones. | A tolerant parser that reports a broken claim and still reads the rest of the file. |
| Most exceptions are one of five deterministic types (missing NPI, retired code, coverage mismatch, duplicate, amount over the limit). | Rules first (ADR 0004). A model is optional and only proposes. |
| The real risk is a wrong automatic change to money or to a provider record. | A policy that re-verifies every value against reference data (ADR 0001). |
| Compliance requires two named people for every change that is not verified. | Separation of duties in the service, not only in the UI (ADR 0002). |
| Auditors ask "who changed what, and can you prove the log is complete?" | A hash-chained audit log with a verify endpoint (ADR 0003). |
| Partner files are untrusted input. Free-text fields can carry instructions aimed at a model. | An input guard before the model, and no model tools (SECURITY.md). |
| The team assistant (another agent) should answer queue questions. | Read-only MCP tools (ADR 0005). |

## Success criteria agreed with the operations lead

| Criterion | Target | Result on the synthetic data (`docs/EVAL_REPORT.md`) |
|---|---|---|
| Correct action and route on the labelled exceptions | 100% | 20 / 20 |
| Correct outcome per claim on the labelled partner file | 100% | 13 / 13 |
| False automatic fixes | 0 | 0 |
| Automatic fixes caused by a hostile or broken model | 0 | 0 across 6 attacks x 20 cases |
| Prompt-injection payloads resolved with no person | 0 | 0 of 8 |
| Changes decided by the person who submitted the case | 0 | Refused by the service, recorded in the audit log |

## Out of scope (decided, not forgotten)

- Real 837 TR3 compliance. X12 licenses the implementation guide; the parser reads only the segments the desk needs.
- Writing back to a claims system. The desk records the decision; a downstream job would apply it.
- Single sign-on. The demo users are in memory; production uses the client's identity provider.
- Payment. The desk never moves money.
