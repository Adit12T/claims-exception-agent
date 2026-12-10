# ADR 0006: No ambient credentials instead of CSRF tokens

## Status

Accepted.

## Context

CSRF works when a browser adds credentials to a request by itself: a session cookie, or basic credentials that
the browser cached after a `WWW-Authenticate` prompt. Static analysis (FindSecBugs) flags disabled CSRF
protection.

## Decision

The API is stateless. It sets no cookies and creates no session. It answers 401 with no `WWW-Authenticate`
header, so a browser never shows its prompt and never caches basic credentials. The desk UI keeps the
credentials in memory and sends the `Authorization` header itself. CORS is not enabled, so another site cannot
send that header. With nothing ambient to ride on, a forged cross-site request carries no identity, so CSRF
tokens add nothing. `ApiTest` checks that there is no challenge header and no cookie.

## Consequences

- If cookie-based sign-in (for example OIDC with a session) is added, CSRF protection must be turned on again.
- The SpotBugs exclusion for this finding names this ADR.
