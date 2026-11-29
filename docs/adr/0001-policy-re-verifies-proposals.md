# ADR 0001: The policy re-verifies each proposal

## Status

Accepted.

## Context

An LLM can return a value that looks correct but is not (for example, an invented NPI). It can also cite
evidence that does not support its value. Text in a claim can try to change the model's instructions.

## Decision

The resolver only proposes. `ResolutionPolicy` checks each corrected value against the reference data itself,
in code, and ignores the resolver's own claims. Each exception type has an allow-list of fields that a
correction can change. A proposal that breaks the contract is replaced by the rule-based proposal.

## Consequences

- A wrong model answer can cause, at worst, a case that waits for a person. It cannot cause an automatic change.
- The rules must stay correct, because they are the fallback. The labelled dataset tests them on each build.
