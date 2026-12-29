# What each exception type needs

| Type | Usual proposal | The evidence must show | Ask the approver to check |
|---|---|---|---|
| `MISSING_NPI` | `RESUBMIT_WITH_CORRECTION` (`providerNpi`) | One active provider with the claim's tax id, and the same NPI as the correction | Is this the provider who gave the service? |
| `MISSING_NPI` | `REJECT_TO_PROVIDER` | No match, more than one match, or an inactive provider | Can the provider send the NPI? |
| `INVALID_CODE` | `RESUBMIT_WITH_CORRECTION` (`procedureCode`) | A crosswalk from the old code to exactly the proposed code, valid on the service date | Does the new code describe the same service? |
| `INVALID_CODE` | `REJECT_TO_PROVIDER` | No crosswalk, or a new code that is not valid on the service date | Can the provider send a valid code? |
| `ELIGIBILITY_MISMATCH` | `RESUBMIT_WITH_CORRECTION` (`planId`) | Coverage under the proposed plan on the service date | Did the member change plans near this date? |
| `ELIGIBILITY_MISMATCH` | `REJECT_TO_PROVIDER` | No coverage on the service date | Is there other coverage? |
| `DUPLICATE_CLAIM` | `VOID_DUPLICATE` | A paid claim marked `identical` | Is it a repeated service and not a copy? |
| `AMOUNT_OVER_LIMIT` | `ESCALATE_TO_ADJUSTER` | The limit | These cases go to an adjuster, not to this queue |

A proposal that changes any other field is not supported, whatever its evidence says.

## Why a case waits although its fix looks correct

Read `policyNotes`. Common reasons: the amount is above the automatic limit, the confidence is below the minimum, the input
guard flagged the text, or the action (a rejection or a void) always needs a person.
