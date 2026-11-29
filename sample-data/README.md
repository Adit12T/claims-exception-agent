# Sample data

All data is synthetic. NPIs use the 1999 prefix and are not real provider numbers.

`exceptions.csv` has one labelled exception per row. The last three columns are the label:
`expected_action`, `expected_route` and a short note. `DatasetEvaluationTest` scores the agent against them.

The reference data that the agent uses is in `src/main/resources/reference/`.
