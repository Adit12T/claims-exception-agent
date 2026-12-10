# Contributing

## Rules

1. Use synthetic data only. Do not add real claims, member data or employer code.
2. Do not commit secrets. Put local values in `.env` (Git ignores it). See `.env.example`.
3. Do not add third-party code to the desk UI. It must work with the strict Content Security Policy.
4. Add a dependency only from a well-known publisher, and say why in the pull request.
5. A change to a security control needs an update to `SECURITY.md` or a new ADR in `docs/adr`.

## Procedure: make a change

1. Create a branch from `main`.
2. Make the change. Add or update tests.
3. Run every check.

   ```sh
   mvn -Psecurity verify
   ./scripts/secret-scan.sh
   ```

4. Open a pull request. Complete the checklist in the template.

## Procedure: add an exception type

1. Add the type to `ExceptionType`.
2. Add a triage rule in `ClaimTriage` and the evidence in `ReferenceData.evidenceFor`.
3. Add a rule in `RuleBasedResolver`. The rule is also the fallback for the model.
4. If a correction is allowed, add its fields to `ResolutionPolicy.CORRECTABLE` and a verification case.
5. Add labelled rows to `sample-data/exceptions.csv`. The evaluation gate must stay at 100%.
