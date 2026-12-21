package io.github.adit12t.claims.intake;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class X12ClaimParserTest {

    private final X12ClaimParser parser = new X12ClaimParser();

    private static final String CLAIM = "NM1*85*2*LAKESIDE FAMILY CLINIC*****XX*1999000011~REF*EI*TX-11~SBR*P*18*PLAN-A~"
            + "NM1*IL*1*DOE*JAN****MI*M1001~CLM*A-1*200.00~DTP*472*D8*20260210~SV1*HC:C300*200.00*UN*1~";

    @Test
    void readsAClaimWithCarriedOverProviderAndSubscriber() {
        var r = parser.parse(CLAIM);
        assertEquals(1, r.claims().size(), r.errors().toString());
        var c = r.claims().get(0);
        assertEquals("A-1", c.claimId());
        assertEquals("M1001", c.memberId());
        assertEquals("PLAN-A", c.planId());
        assertEquals("1999000011", c.providerNpi());
        assertEquals("TX-11", c.providerTaxId());
        assertEquals("C300", c.procedureCode());
        assertEquals(LocalDate.of(2026, 2, 10), c.serviceDate());
        assertEquals(new BigDecimal("200.00"), c.amount());
    }

    @Test
    void renderingProviderOverridesBillingProvider() {
        var r = parser.parse(CLAIM.replace("DTP*472", "NM1*82*1*SMITH*ANA****XX*1999000066~DTP*472"));
        assertEquals("1999000066", r.claims().get(0).providerNpi());
        assertEquals("ANA SMITH", r.claims().get(0).providerName());
    }

    @Test
    void usesTheSeparatorsTheIsaHeaderDeclares() {
        String isa = "ISA|00|          |00|          |ZZ|SENDER         |ZZ|RECEIVER       |261201|0900|^|00501|000000001|0|T|>\n";
        assertEquals(106, isa.length());
        String body = CLAIM.replace('*', '|').replace('~', '\n').replace("HC:C300", "HC>C300");
        var r = parser.parse(isa + body);
        assertEquals(1, r.claims().size(), r.errors().toString());
        assertEquals("C300", r.claims().get(0).procedureCode());
    }

    @Test
    void aBrokenClaimIsReportedAndTheRestIsStillRead() {
        String broken = CLAIM.replace("CLM*A-1", "CLM*A-0*10.00~DTP*472*D8*2026999~SV1*HC:C300*1*UN*1~CLM*A-1");
        var r = parser.parse(broken);
        assertEquals(1, r.claims().size());
        assertEquals(1, r.errors().size());
        assertEquals("A-0", r.errors().get(0).claimId());
        assertTrue(r.errors().get(0).message().contains("service date"));
    }

    @Test
    void rejectsHostileIdsAndAmountsWithoutEchoingThem() {
        var r = parser.parse(CLAIM.replace("CLM*A-1*200.00", "CLM*<script>*1e9"));
        assertEquals(0, r.claims().size());
        assertTrue(r.errors().get(0).message().startsWith("CLM01"));
        assertTrue(r.errors().stream().noneMatch(e -> e.message().contains("<script>")));
    }

    @Test
    void limitsBoundTheWork() {
        var r = parser.parse("CLM*" + "A".repeat(600) + "~");
        assertTrue(r.errors().get(0).message().contains("too long"));

        StringBuilder many = new StringBuilder("SBR*P*18*PLAN-A~NM1*IL*1*DOE*JAN****MI*M1001~");
        for (int i = 0; i < X12ClaimParser.MAX_CLAIMS + 50; i++) {
            many.append("CLM*C-").append(i).append("*1.00~DTP*472*D8*20260210~SV1*HC:C300*1*UN*1~");
        }
        var big = parser.parse(many.toString());
        assertEquals(X12ClaimParser.MAX_CLAIMS, big.claims().size());
        assertTrue(big.errors().stream().anyMatch(e -> e.message().contains("rest ignored")));
    }

    @Test
    void emptyOrBadHeaderIsAnError() {
        assertEquals("empty file", parser.parse("  ").errors().get(0).message());
        String badIsa = "ISA*00*" + " ".repeat(98) + "A";
        assertTrue(parser.parse(badIsa).errors().get(0).message().contains("separators"));
    }

    @Test
    void aFileWithoutClaimsSaysSo() {
        var r = parser.parse("hello, this is not X12 at all");
        assertEquals(0, r.claims().size());
        assertEquals(1, r.errors().size());
        assertTrue(r.errors().get(0).message().startsWith("no claims found"), r.errors().toString());
    }
}
