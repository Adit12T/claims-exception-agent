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
    }
}
