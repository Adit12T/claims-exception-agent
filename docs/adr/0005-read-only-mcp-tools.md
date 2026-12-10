# ADR 0005: MCP tools are read-only

## Status

Accepted.

## Context

Other agents (for example a team assistant) need to answer "what waits for me?" and "why was this case
escalated?". The Model Context Protocol (MCP) is the standard way to give them tools. A write tool would let a
model approve or void a claim, which removes the second person that ADR 0002 requires.

## Decision

`DeskTools` exposes five tools at `/mcp` (Streamable HTTP). Each tool is annotated `readOnlyHint=true` and
`destructiveHint=false`. No tool changes a case. Member ids are masked in every result. The endpoint needs the
same authentication as the REST API. `DeskToolsTest` fails if a tool with a write-like name or a write hint
is added.

## Consequences

- An agent can read and explain the desk, but only a person in the approver role can change a case.
- A future write tool needs a new ADR and the same separation of duties as the REST API.
