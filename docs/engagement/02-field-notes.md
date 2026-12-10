# Field notes: what generalizes

> Fictional engagement; see `01-discovery.md`.

## Reusable pattern (take to the next client)

1. **Parse tolerantly, report precisely.** Read messy partner files, report each broken record with its segment
   number, never echo the raw data, and keep going.
2. **Rules first.** Classify with rules. Send only the ambiguous remainder to a model.
3. **Propose, then verify in code.** A model returns a structured proposal that cites evidence ids. A policy
   re-checks every value against the source of truth and ignores what the model says about itself.
4. **Two people for anything unverified.** Enforce it in the service and record refusals.
5. **Prove the log.** Hash-chain the audit trail and expose a verify call.
6. **Read-only tools for other agents.** Mask personal data in every tool result.
7. **Ship the gate with the code.** An evaluation test that fails the build on one false automatic fix.

## What should become product

- The policy contract (allow-listed fields per exception type, evidence-backed verification) as a library.
- The evaluation gate and the red-team payload list as a shared test kit.

## What I chose not to build

- A chat interface for analysts. The work is a queue with decisions, not a conversation.
- Model tool calls that change data. The model has no tools.
- A vector store. The evidence is structured reference data; retrieval by similarity adds risk and no value here.

## What broke during the build, and the fix

| What broke | Fix |
|---|---|
| A provider name with an HTML tag was auto-resolved, because the tax id was valid. The UI escaped it, so nothing ran, but a person never saw the strange name. | The input guard now flags markup. Such a case always waits for a person. The payload is in the red-team suite. |
| The desk UI showed the word "null" under the evidence. `replaceChildren` turns a `null` argument into text. | Filter empty parts before rendering. |
| Spring Security 7 adds a `FACTOR_PASSWORD` authority, which showed as a role in the UI. | `/me` returns only `ROLE_` authorities. |
