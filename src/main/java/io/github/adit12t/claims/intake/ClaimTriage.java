package io.github.adit12t.claims.intake;

import io.github.adit12t.claims.domain.ExceptionType;
import io.github.adit12t.claims.intake.X12ClaimParser.ParsedClaim;
import io.github.adit12t.claims.resolve.ReferenceData;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Deterministic triage: decides, without a model, whether a parsed claim is clean or which exception it raises.
 * Checks run in a fixed order and the first failure wins, so each claim raises at most one exception.
 * Most claims never reach a resolver; that is the point of doing this step with rules.
 */
public final class ClaimTriage {

    private static final Pattern NPI = Pattern.compile("\\d{10}");

    private final ReferenceData reference;

    public ClaimTriage(ReferenceData reference) {
        this.reference = reference;
    }

    public Optional<ExceptionType> classify(ParsedClaim c) {
        if (c.providerNpi() == null || !NPI.matcher(c.providerNpi()).matches() || !reference.isActiveProvider(c.providerNpi())) {
            return Optional.of(ExceptionType.MISSING_NPI);
        }
        if (!reference.isCodeValidOn(c.procedureCode(), c.serviceDate())) {
            return Optional.of(ExceptionType.INVALID_CODE);
        }
        if (!reference.planCovers(c.memberId(), c.planId(), c.serviceDate())) {
            return Optional.of(ExceptionType.ELIGIBILITY_MISMATCH);
        }
        if (reference.hasPaidClaimOn(c.memberId(), c.serviceDate())) {
            return Optional.of(ExceptionType.DUPLICATE_CLAIM);
        }
        if (c.amount().compareTo(reference.autoLimit()) > 0) {
            return Optional.of(ExceptionType.AMOUNT_OVER_LIMIT);
        }
        return Optional.empty();
    }
}
