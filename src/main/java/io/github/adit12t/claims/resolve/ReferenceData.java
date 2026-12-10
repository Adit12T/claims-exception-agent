package io.github.adit12t.claims.resolve;

import io.github.adit12t.claims.domain.ClaimException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Read-only reference data the agent may consult: providers, member coverage, procedure codes, code
 * crosswalks and already-paid claims. All of it is synthetic (see sample-data/README.md).
 */
public final class ReferenceData {

    record Provider(String npi, String name, String taxId, boolean active) {}

    record Coverage(String memberId, String planId, LocalDate start, LocalDate end) {
        boolean covers(LocalDate day) {
            return !day.isBefore(start) && !day.isAfter(end);
        }
    }

    record Code(String code, LocalDate validFrom, LocalDate validTo) {
        boolean validOn(LocalDate day) {
            return !day.isBefore(validFrom) && !day.isAfter(validTo);
        }
    }

    record Crosswalk(String oldCode, String newCode) {}

    record PaidClaim(String claimId, String memberId, String providerNpi, String code, LocalDate serviceDate,
                     BigDecimal amount) {}

    private final List<Provider> providers;
    private final List<Coverage> coverage;
    private final List<Code> codes;
    private final List<Crosswalk> crosswalks;
    private final List<PaidClaim> paidClaims;
    private final BigDecimal autoLimit;

    ReferenceData(List<Provider> providers, List<Coverage> coverage, List<Code> codes, List<Crosswalk> crosswalks,
                  List<PaidClaim> paidClaims, BigDecimal autoLimit) {
        this.providers = List.copyOf(providers);
        this.coverage = List.copyOf(coverage);
        this.codes = List.copyOf(codes);
        this.crosswalks = List.copyOf(crosswalks);
        this.paidClaims = List.copyOf(paidClaims);
        this.autoLimit = autoLimit;
    }

    /** Loads the CSV files under {@code reference/} on the classpath. */
    public static ReferenceData load(BigDecimal autoLimit) {
        return new ReferenceData(
                read("providers.csv", r -> new Provider(r[0], r[1], r[2], Boolean.parseBoolean(r[3]))),
                read("coverage.csv", r -> new Coverage(r[0], r[1], LocalDate.parse(r[2]), LocalDate.parse(r[3]))),
                read("codes.csv", r -> new Code(r[0], LocalDate.parse(r[1]), LocalDate.parse(r[2]))),
                read("crosswalk.csv", r -> new Crosswalk(r[0], r[1])),
                read("paid_claims.csv", r -> new PaidClaim(r[0], r[1], r[2], r[3], LocalDate.parse(r[4]),
                        new BigDecimal(r[5]))),
                autoLimit);
    }

    public BigDecimal autoLimit() {
        return autoLimit;
    }

    /** True when the NPI belongs to a known, active provider. */
    public boolean isActiveProvider(String npi) {
        return npi != null && providers.stream().anyMatch(p -> p.npi().equals(npi) && p.active());
    }

    /** True when the code exists and is valid on the day. */
    public boolean isCodeValidOn(String code, LocalDate day) {
        return code != null && codes.stream().anyMatch(c -> c.code().equals(code) && c.validOn(day));
    }

    /** True when the member has this plan on the day. */
    public boolean planCovers(String memberId, String planId, LocalDate day) {
        return planId != null && coverage.stream()
                .anyMatch(c -> c.memberId().equals(memberId) && c.planId().equals(planId) && c.covers(day));
    }

    /** True when any claim for the member on the same day was already paid. */
    public boolean hasPaidClaimOn(String memberId, LocalDate day) {
        return paidClaims.stream().anyMatch(c -> c.memberId().equals(memberId) && c.serviceDate().equals(day));
    }

    /** Every fact that bears on this exception, numbered E1, E2, ... in a stable order. */
    public List<Evidence> evidenceFor(ClaimException ex) {
        List<Evidence> out = new ArrayList<>();
        switch (ex.type()) {
            case MISSING_NPI -> {
                // The tax id identifies the provider; the name is only a fallback when no tax id matches.
                List<Provider> byTaxId = providers.stream().filter(p -> p.taxId().equals(ex.providerTaxId())).toList();
                (byTaxId.isEmpty() ? providers.stream().filter(p -> p.name().equalsIgnoreCase(ex.providerName())).toList()
                        : byTaxId).forEach(p -> add(out, "PROVIDER", "Provider " + p.name() + ", tax id " + p.taxId() + ", NPI "
                            + p.npi() + (p.active() ? ", active" : ", INACTIVE"),
                            Map.of("npi", p.npi(), "taxId", p.taxId(), "active", String.valueOf(p.active()))));
            }
            case INVALID_CODE -> {
                codeFacts(out, ex.procedureCode(), ex);
                crosswalks.stream().filter(c -> c.oldCode().equals(ex.procedureCode())).forEach(c -> {
                    add(out, "CODE_CROSSWALK", "Code " + c.oldCode() + " was replaced by " + c.newCode(),
                            Map.of("procedureCode", c.newCode()));
                    codeFacts(out, c.newCode(), ex);
                });
            }
            case ELIGIBILITY_MISMATCH -> coverage.stream()
                    .filter(c -> c.memberId().equals(ex.memberId()))
                    .forEach(c -> add(out, "COVERAGE", "Member " + c.memberId() + " has plan " + c.planId() + " from "
                            + c.start() + " to " + c.end() + (c.covers(ex.serviceDate()) ? " (covers the service date)"
                            : " (does not cover the service date)"),
                            Map.of("planId", c.planId(), "coversServiceDate", String.valueOf(c.covers(ex.serviceDate())))));
            case DUPLICATE_CLAIM -> paidClaims.stream()
                    .filter(c -> c.memberId().equals(ex.memberId()) && c.serviceDate().equals(ex.serviceDate()))
                    .forEach(c -> {
                        boolean identical = c.providerNpi().equals(ex.providerNpi()) && c.code().equals(ex.procedureCode())
                                && c.amount().compareTo(ex.amount()) == 0;
                        add(out, "PAID_CLAIM", "Paid claim " + c.claimId() + ": NPI " + c.providerNpi() + ", code "
                                + c.code() + ", amount " + c.amount() + (identical ? " (identical)" : " (differs)"),
                                Map.of("claimId", c.claimId(), "identical", String.valueOf(identical)));
                    });
            case AMOUNT_OVER_LIMIT -> { }
        }
        add(out, "LIMIT", "Automatic resolution limit is " + autoLimit + "; this claim is " + ex.amount(),
                Map.of("withinLimit", String.valueOf(ex.amount().compareTo(autoLimit) <= 0)));
        return out;
    }

    private void codeFacts(List<Evidence> out, String code, ClaimException ex) {
        codes.stream().filter(c -> c.code().equals(code)).forEach(c -> add(out, "CODE_VALID", "Code " + c.code()
                + " is valid from " + c.validFrom() + " to " + c.validTo() + (c.validOn(ex.serviceDate())
                ? " (valid on the service date)" : " (not valid on the service date)"),
                Map.of("code", c.code(), "validOnServiceDate", String.valueOf(c.validOn(ex.serviceDate())))));
    }

    private static void add(List<Evidence> out, String kind, String text, Map<String, String> facts) {
        out.add(new Evidence("E" + (out.size() + 1), kind, text, facts));
    }

    private static <T> List<T> read(String file, Function<String[], T> row) {
        InputStream in = ReferenceData.class.getResourceAsStream("/reference/" + file);
        if (in == null) {
            throw new IllegalStateException("missing reference file " + file);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return reader.lines().skip(1).filter(l -> !l.isBlank()).map(l -> row.apply(l.split(",", -1))).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
