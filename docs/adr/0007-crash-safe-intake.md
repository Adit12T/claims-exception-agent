# ADR 0007: Crash-safe intake

## Status

Accepted.

## Context

A partner file can hold 500 claims, and a model call can take seconds. If the process stops in the middle, the
desk must not lose claims, open a case twice or have a decision with no audit entry. Before this change:

- A case and its audit entries were stored separately. A crash between the two left a decision nobody could explain.
- An intake ran inside one HTTP request. After a crash, someone had to notice and send the file again.
- A worker that was slow, not dead, could overwrite a case that another worker had finished.

## Decision

1. **One transaction** (`Ledger`) for a change and its audit entries. The model call happens before it.
2. **Steps that can run again.** A claim that has a case keeps it. The check runs again inside the transaction, so a
   late worker changes nothing. An ended job stays as it is.
3. **The database holds the job**: the file, the progress and the result. The job id is a hash of the file and the user.
4. **Two runners for the same steps.** The default runs in the application and needs no other system. Temporal is optional.
5. **Overdue approvals go to an adjuster.** Time never approves a case.

## Why Temporal is optional

The steps are correct without it, and for one application instance the database is enough. Temporal adds value when
several workers share the load, when steps need different retry rules, or when operators want to see the history of
each job. The cost is one more system to run. Temporal gets only the job id, so no claim data leaves the database.

The approval limit does not use a workflow timer. The creation time is in the database, so a periodic query is enough.

## Consequences

- `CrashRecoveryTest` stops the work at 14 points and compares the audit log with a run that had no crash. It also
  wakes a stuck Temporal worker after another one finished its job.
- `scripts/crash-test.py` does the same with `SIGKILL` on a real process and PostgreSQL. CI runs it for both runners.
- A claim that is refused because its id was used with other data is refused again on a repeat, and each refusal is audited.
- More than one application instance still needs work: a conflict on the audit sequence makes one of them fail and retry.
