# ADR 0003: Hash-chained audit log

## Status

Accepted.

## Context

Auditors must see who proposed, approved or rejected each change. A person with database access can edit rows.

## Decision

Each audit entry stores the SHA-256 of its fields and of the previous entry's hash. The fields are
length-prefixed, so a separator inside a value cannot make two entries hash the same. Times are stored as
ISO text, so the hash input is the same after a read. `GET /audit/verify` finds the first broken entry.

## Consequences

- An edit, a deletion or a change of order is detected.
- The chain does not prevent edits. To protect the latest hash, copy it to a separate store at intervals.
