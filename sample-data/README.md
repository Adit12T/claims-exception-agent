# Sample data

All data is synthetic. NPIs use the 1999 prefix and are not real provider numbers.

| File | Contents |
|---|---|
| `exceptions.csv` | One labelled exception per row. The last three columns are the label: `expected_action`, `expected_route` and a short note. |
| `x12-expected.csv` | The expected outcome for each claim in `src/main/resources/static/samples/northgate-837.x12`: `CLEAN`, an exception type and status, or `PARSE_ERROR`. |

`EvalReportTest` scores the agent against both files and writes `target/eval-report.md`.

The partner file is written for this project. It is 837P-shaped and has defects on purpose: a lower-case
segment id, CR/LF between segments, a date that does not exist, a claim with no service line, an amount that is
not a number, and instruction text in a provider name. It is not an X12 example file.

The reference data that the agent uses is in `src/main/resources/reference/`.
