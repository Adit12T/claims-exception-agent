# ADR 0004: Rules triage every claim before any model

## Status

Accepted.

## Context

The client asked to "use AI to clear the queue". Discovery showed that most exceptions in the partner files
fall into a few deterministic types: missing NPI, retired procedure code, coverage mismatch, duplicate,
amount over the limit. Rules detect these types exactly, at no cost, and the result is easy to explain.

## Decision

`ClaimTriage` classifies each parsed claim with rules, in a fixed order. A clean claim opens no case. Only an
exception goes to `CaseService`, and only there can a model propose a fix. The model is optional: with no model
configured, the rule-based resolver handles every type.

## Consequences

- The model sees only the ambiguous part of the work, so cost and risk stay small.
- The labelled X12 file (`sample-data/x12-expected.csv`) tests the triage on each build.
- A new exception type needs a rule first. This is deliberate: the rule is also the fallback.
