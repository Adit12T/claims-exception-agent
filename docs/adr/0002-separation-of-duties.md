# ADR 0002: The submitter cannot approve their own case

## Status

Accepted.

## Context

Rejections and voids change the outcome of a claim. A role check alone lets one person with both roles
submit and approve the same change.

## Decision

`CaseService` refuses a decision when the approver is the person who submitted the case. The refusal goes
into the audit log. The `lead` demo user has both roles to show this.

## Consequences

Each decision that changes a claim has two named people in the audit log.
