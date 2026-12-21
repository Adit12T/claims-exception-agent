package io.github.adit12t.claims.intake;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads professional claims from an 837P-shaped X12 file. It handles the subset of segments the desk needs
 * (SBR, NM1, REF, CLM, DTP, SV1). It is not an implementation of the X12 TR3 implementation guide, which is
 * licensed by X12 (https://x12.org/licensing).
 *
 * <p>The parser is written for messy partner files: it accepts CR/LF between segments, the separators that the
 * ISA header declares, lower-case segment ids and stray whitespace. A broken claim becomes a {@link ParseError}
 * and the rest of the file is still read. Hard limits bound the work, so a hostile file cannot exhaust memory.
 */
public final class X12ClaimParser {

    public static final int MAX_SEGMENTS = 20_000;
    public static final int MAX_CLAIMS = 500;
    public static final int MAX_SEGMENT_LENGTH = 512;

    private static final Pattern CLAIM_ID = Pattern.compile("[A-Za-z0-9-]{1,36}");
    private static final Pattern AMOUNT = Pattern.compile("\\d{1,8}(\\.\\d{1,2})?");
    private static final DateTimeFormatter D8 = DateTimeFormatter.BASIC_ISO_DATE;

    /** One claim as read from the file, before any business check. */
    public record ParsedClaim(String claimId, String memberId, String planId, String providerName,
                              String providerTaxId, String providerNpi, String procedureCode, LocalDate serviceDate,
                              BigDecimal amount) {}

    /** A problem with one segment or claim. {@code segment} is 1-based. The raw data is not echoed back. */
    public record ParseError(int segment, String claimId, String message) {}

    public record Result(List<ParsedClaim> claims, List<ParseError> errors, int segments) {
        public Result {
            claims = List.copyOf(claims);
            errors = List.copyOf(errors);
        }
    }

    /** Context that carries over from earlier loops (billing provider, subscriber) to later claims. */
    private static final class Context {
        String billingName, billingNpi, billingTaxId, memberId, planId;
        String inLoop = "";
    }

    /** A claim being built from its segments. */
    private static final class Draft {
        final int segment;
        final String claimId;
        final BigDecimal amount;
        String renderingName, renderingNpi, code;
        LocalDate serviceDate;
        String error;

        Draft(int segment, String claimId, BigDecimal amount) {
            this.segment = segment;
            this.claimId = claimId;
            this.amount = amount;
        }
    }

    public Result parse(String text) {
        List<ParsedClaim> claims = new ArrayList<>();
        List<ParseError> errors = new ArrayList<>();
        if (text == null || text.isBlank()) {
            errors.add(new ParseError(0, null, "empty file"));
            return new Result(claims, errors, 0);
        }
        String body = text.strip();
        char element = '*';
        char component = ':';
        char terminator = '~';
        if (body.regionMatches(true, 0, "ISA", 0, 3) && body.length() > 105) {
            element = body.charAt(3);
            component = body.charAt(104);
            terminator = body.charAt(105);
            if (Character.isLetterOrDigit(element) || Character.isLetterOrDigit(terminator) || element == terminator) {
                errors.add(new ParseError(1, null, "ISA header declares invalid separators"));
                return new Result(claims, errors, 0);
            }
        }

        Context ctx = new Context();
        Draft draft = null;
        int index = 0;
        int start = 0;
        while (start < body.length()) {
            int end = body.indexOf(terminator, start);
            if (end < 0) {
                end = body.length();
            }
            String raw = body.substring(start, end).strip();
            start = end + 1;
            if (raw.isEmpty()) {
                continue;
            }
            index++;
            if (index > MAX_SEGMENTS) {
                errors.add(new ParseError(index, null, "file has more than " + MAX_SEGMENTS + " segments; rest ignored"));
                break;
            }
            if (raw.length() > MAX_SEGMENT_LENGTH) {
                errors.add(new ParseError(index, draft == null ? null : draft.claimId, "segment is too long"));
                if (draft != null) {
                    draft.error = "contains a segment that is too long";
                }
                continue;
            }
            String[] e = split(raw, element);
            String id = asciiUpper(e[0]);
            switch (id) {
                case "SBR" -> {
                    finish(draft, ctx, claims, errors);
                    draft = null;
                    ctx.planId = blankToNull(at(e, 3));
                    ctx.memberId = null;
                }
                case "NM1" -> {
                    String qualifier = at(e, 1);
                    String name = joinName(at(e, 3), at(e, 4));
                    String idQualifier = at(e, 8);
                    String idValue = blankToNull(at(e, 9));
                    switch (qualifier) {
                        case "85" -> {
                            finish(draft, ctx, claims, errors);
                            draft = null;
                            ctx.billingName = name;
                            ctx.billingNpi = "XX".equals(idQualifier) ? idValue : null;
                            ctx.billingTaxId = null;
                            ctx.inLoop = "85";
                        }
                        case "IL" -> {
                            ctx.memberId = "MI".equals(idQualifier) ? idValue : null;
                            ctx.inLoop = "IL";
                        }
                        case "82" -> {
                            if (draft != null) {
                                draft.renderingName = name;
                                draft.renderingNpi = "XX".equals(idQualifier) ? idValue : null;
                            }
                            ctx.inLoop = "82";
                        }
                        default -> ctx.inLoop = qualifier;
                    }
                }
                case "REF" -> {
                    if ("EI".equals(at(e, 1)) && "85".equals(ctx.inLoop)) {
                        ctx.billingTaxId = blankToNull(at(e, 2));
                    }
                }
                case "CLM" -> {
                    finish(draft, ctx, claims, errors);
                    if (claims.size() + errors.size() >= MAX_CLAIMS) {
                        errors.add(new ParseError(index, null, "file has more than " + MAX_CLAIMS + " claims; rest ignored"));
                        draft = null;
                        start = body.length();
                        continue;
                    }
                    String claimId = at(e, 1);
                    String amount = at(e, 2);
                    if (!CLAIM_ID.matcher(claimId).matches()) {
                        errors.add(new ParseError(index, null, "CLM01 claim id must be 1-36 letters, digits or dashes"));
                        draft = null;
                    } else if (!AMOUNT.matcher(amount).matches()) {
                        errors.add(new ParseError(index, claimId, "CLM02 amount is not a valid number"));
                        draft = null;
                    } else {
                        draft = new Draft(index, claimId, new BigDecimal(amount));
                    }
                    ctx.inLoop = "CLM";
                }
                case "DTP" -> {
                    if (draft != null && "472".equals(at(e, 1))) {
                        String value = at(e, 3);
                        try {
                            draft.serviceDate = LocalDate.parse("RD8".equals(at(e, 2)) && value.length() >= 8
                                    ? value.substring(0, 8) : value, D8);
                        } catch (DateTimeParseException ex) {
                            draft.error = "DTP*472 service date is not a valid CCYYMMDD date";
                        }
                    }
                }
                case "SV1" -> {
                    if (draft != null && draft.code == null) {
                        String[] composite = split(at(e, 1), component);
                        draft.code = composite.length > 1 && "HC".equals(composite[0]) ? blankToNull(composite[1]) : null;
                        if (draft.code == null) {
                            draft.error = "SV1 has no HC procedure code";
                        }
                    }
                }
                case "SE", "GE", "IEA" -> {
                    finish(draft, ctx, claims, errors);
                    draft = null;
                }
                default -> { /* segments the desk does not need */ }
            }
        }
        finish(draft, ctx, claims, errors);
        if (claims.isEmpty() && errors.isEmpty()) {
            // Without this, a file that is not an 837 at all reads as "0 claims, nothing wrong".
            errors.add(new ParseError(0, null, "no claims found: the file has no CLM segments (is it an 837 file?)"));
        }
        return new Result(claims, errors, Math.min(index, MAX_SEGMENTS));
    }

    private static void finish(Draft d, Context ctx, List<ParsedClaim> claims, List<ParseError> errors) {
        if (d == null) {
            return;
        }
        String error = d.error;
        if (error == null && ctx.memberId == null) {
            error = "no subscriber (NM1*IL with MI id) before the claim";
        }
        if (error == null && d.serviceDate == null) {
            error = "no service date (DTP*472)";
        }
        if (error == null && d.code == null) {
            error = "no service line (SV1)";
        }
        if (error != null) {
            errors.add(new ParseError(d.segment, d.claimId, error));
            return;
        }
        boolean rendering = d.renderingName != null;
        claims.add(new ParsedClaim(d.claimId, ctx.memberId, ctx.planId,
                rendering ? d.renderingName : ctx.billingName,
                ctx.billingTaxId,
                rendering ? d.renderingNpi : ctx.billingNpi,
                d.code, d.serviceDate, d.amount));
    }

    private static String[] split(String s, char sep) {
        List<String> parts = new ArrayList<>();
        int from = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == sep) {
                parts.add(s.substring(from, i).strip());
                from = i + 1;
            }
        }
        parts.add(s.substring(from).strip());
        return parts.toArray(String[]::new);
    }

    /** Segment ids are ASCII; this avoids locale- and Unicode-dependent case mapping. */
    private static String asciiUpper(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'a' && c <= 'z' ? (char) (c - 32) : c);
        }
        return b.toString();
    }

    private static String at(String[] e, int i) {
        return i < e.length ? e[i] : "";
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String joinName(String last, String first) {
        String name = (first == null || first.isBlank() ? "" : first + " ") + (last == null ? "" : last);
        return name.isBlank() ? null : name.strip();
    }
}
