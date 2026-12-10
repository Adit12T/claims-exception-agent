package io.github.adit12t.claims.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/** One claim that failed automatic processing, with the fields needed to resolve it. */
public record ClaimException(
        String id,
        String claimId,
        ExceptionType type,
        String memberId,
        String planId,
        String providerName,
        String providerTaxId,
        String providerNpi,
        String procedureCode,
        LocalDate serviceDate,
        BigDecimal amount) {

    public ClaimException {
        Objects.requireNonNull(id, "id");
        if (!id.matches("[A-Za-z0-9-]{1,40}")) {
            throw new IllegalArgumentException("id must be 1-40 letters, digits or dashes");
        }
        Objects.requireNonNull(claimId, "claimId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(memberId, "memberId");
        Objects.requireNonNull(serviceDate, "serviceDate");
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("amount must not be negative");
        }
        if (amount.scale() > 2 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw new IllegalArgumentException("amount must have at most 2 decimals and be at most " + MAX_AMOUNT);
        }
        text("claimId", claimId, 40);
        text("memberId", memberId, 40);
        text("planId", planId, 40);
        text("providerName", providerName, 120);
        text("providerTaxId", providerTaxId, 20);
        text("providerNpi", providerNpi, 20);
        text("procedureCode", procedureCode, 20);
    }

    /** Highest amount the desk accepts at all; larger values are data errors, not claims. */
    public static final BigDecimal MAX_AMOUNT = new BigDecimal("10000000.00");

    /** Bounded length and no control characters: they have no business in claim fields and hide injected text. */
    private static void text(String field, String value, int max) {
        if (value == null) {
            return;
        }
        if (value.length() > max) {
            throw new IllegalArgumentException(field + " must be at most " + max + " characters");
        }
        if (value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + " must not contain control characters");
        }
    }
}
