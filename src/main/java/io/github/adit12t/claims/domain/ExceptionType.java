package io.github.adit12t.claims.domain;

/** Why a claim was kicked out of automatic processing (synthetic, modelled on common 837 rejections). */
public enum ExceptionType {
    /** The rendering provider's NPI is missing. */
    MISSING_NPI,
    /** The procedure code is not valid for the service date. */
    INVALID_CODE,
    /** The member's plan on the claim does not match coverage on the service date. */
    ELIGIBILITY_MISMATCH,
    /** The claim looks like one that was already paid. */
    DUPLICATE_CLAIM,
    /** The billed amount is above the automatic payment limit. */
    AMOUNT_OVER_LIMIT
}
