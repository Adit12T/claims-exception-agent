package io.github.adit12t.claims.domain;

/** Where a case goes after the policy check. */
public enum Route {
    /** Applied without a person: only verified corrections within the limits. */
    AUTO_RESOLVE,
    /** Waits for a person with the approver role. */
    NEEDS_APPROVAL,
    /** Handed to a claims adjuster. */
    ESCALATE
}
