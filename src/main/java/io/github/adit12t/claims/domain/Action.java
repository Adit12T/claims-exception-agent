package io.github.adit12t.claims.domain;

/** What to do with an exception. Only a verified correction can ever be applied without a person. */
public enum Action {
    /** Fix named fields from reference data and resubmit the claim. */
    RESUBMIT_WITH_CORRECTION,
    /** Send the claim back to the provider to fix. */
    REJECT_TO_PROVIDER,
    /** Void a duplicate so it is not paid twice. Changes money: always needs approval. */
    VOID_DUPLICATE,
    /** A claims adjuster must decide. */
    ESCALATE_TO_ADJUSTER
}
