package io.github.adit12t.claims;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End to end over HTTP: roles, separation of duties and the audit chain, on the real Spring context. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "claims.users.analyst-password=analyst-pass-123",
        "claims.users.approver-password=approver-pass-123",
        "claims.users.lead-password=lead-pass-123"})
class ApiTest {

    private static final String X003 = """
            {"id":"API-003","claimId":"CLM-003","type":"MISSING_NPI","memberId":"M1004","planId":"PLAN-B",
             "providerName":"Old Mill Therapy","providerTaxId":"TX-33","providerNpi":"","procedureCode":"C300",
             "serviceDate":"2026-02-12","amount":90.00}""";

    private static final String X001 = X003.replace("API-003", "API-001").replace("Old Mill Therapy", "Lakeside Family Clinic")
            .replace("TX-33", "TX-11").replace("M1004", "M1001").replace("PLAN-B", "PLAN-A");

    @Value("${local.server.port}")
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> call(String method, String path, String user, String body) throws Exception {
        return call(method, path, user, body, "application/json");
    }

    private HttpResponse<String> call(String method, String path, String user, String body, String contentType,
                                      String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", contentType)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (user != null) {
            String token = user + ":" + user + "-pass-123";
            b.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(token.getBytes(StandardCharsets.UTF_8)));
        }
        if (headers.length > 0) {
            b.headers(headers);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void approvalFlowEnforcesRolesAndSeparationOfDuties() throws Exception {
        assertEquals(401, call("POST", "/cases", null, X003).statusCode());
        assertEquals(403, call("POST", "/cases", "approver", X003).statusCode());

        HttpResponse<String> created = call("POST", "/cases", "lead", X003);
        assertEquals(200, created.statusCode());
        assertTrue(created.body().contains("\"status\":\"PENDING_APPROVAL\""), created.body());

        assertEquals(403, call("POST", "/cases/CASE-API-003/approve", "analyst", "{}").statusCode());
        HttpResponse<String> self = call("POST", "/cases/CASE-API-003/approve", "lead", "{\"note\":\"mine\"}");
        assertEquals(403, self.statusCode());
        assertTrue(self.body().contains("SELF_APPROVAL"));

        HttpResponse<String> ok = call("POST", "/cases/CASE-API-003/approve", "approver", "{\"note\":\"confirmed\"}");
        assertEquals(200, ok.statusCode(), ok.body());
        assertTrue(ok.body().contains("\"status\":\"APPROVED\""));
        assertEquals(409, call("POST", "/cases/CASE-API-003/reject", "approver", "{}").statusCode());

        HttpResponse<String> stored = call("GET", "/cases/CASE-API-003", "analyst", null);
        assertTrue(stored.body().contains("\"decidedBy\":\"approver\""), stored.body());
        assertEquals(404, call("GET", "/cases/CASE-none", "analyst", null).statusCode());
    }

    @Test
    void verifiedFixIsAutoResolvedAndTheAuditChainIsIntact() throws Exception {
        HttpResponse<String> created = call("POST", "/cases", "analyst", X001);
        assertEquals(200, created.statusCode(), created.body());
        assertTrue(created.body().contains("\"status\":\"AUTO_RESOLVED\""), created.body());
        assertTrue(created.body().contains("1999000011"));

        HttpResponse<String> verify = call("GET", "/audit/verify", "analyst", null);
        assertTrue(verify.body().contains("\"intact\":true"), verify.body());
    }

    @Test
    void invalidInputIsABadRequest() throws Exception {
        HttpResponse<String> negative = call("POST", "/cases", "analyst", X001.replace("90.00", "-1"));
        assertEquals(400, negative.statusCode());
        assertTrue(negative.body().contains("amount must not be negative"), negative.body());
        HttpResponse<String> missing = call("POST", "/cases", "analyst", "{\"id\":\"API-X\",\"type\":\"MISSING_NPI\"}");
        assertEquals(400, missing.statusCode());
        assertTrue(missing.body().contains("claimId is required"), missing.body());
    }

    @Test
    void replayWithOtherDataIsAConflict() throws Exception {
        String original = X001.replace("API-001", "API-REPLAY");
        assertEquals(200, call("POST", "/cases", "analyst", original).statusCode());
        assertEquals(200, call("POST", "/cases", "analyst", original).statusCode());
        HttpResponse<String> changed = call("POST", "/cases", "analyst", original.replace("90.00", "900.00"));
        assertEquals(409, changed.statusCode(), changed.body());
    }

    @Test
    void securityHeadersAndNoBrowserCredentialChallenge() throws Exception {
        HttpResponse<String> page = call("GET", "/", null, null);
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("Exception Desk"));
        String csp = page.headers().firstValue("Content-Security-Policy").orElse("");
        assertTrue(csp.contains("script-src 'self'") && csp.contains("frame-ancestors 'none'"), csp);
        assertFalse(csp.contains("unsafe-inline"), csp);
        assertEquals("nosniff", page.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertEquals("DENY", page.headers().firstValue("X-Frame-Options").orElse(""));
        assertEquals("no-referrer", page.headers().firstValue("Referrer-Policy").orElse(""));

        HttpResponse<String> denied = call("GET", "/cases/pending", null, null);
        assertEquals(401, denied.statusCode());
        // No challenge: a browser never caches basic credentials, so a cross-site request carries none.
        assertTrue(denied.headers().firstValue("WWW-Authenticate").isEmpty());
        assertTrue(call("GET", "/cases/pending", "analyst", null).headers().firstValue("Set-Cookie").isEmpty());
    }

    @Test
    void passwordGuessingIsThrottled() throws Exception {
        String bad = "Basic " + Base64.getEncoder().encodeToString("mallory:guess".getBytes(StandardCharsets.UTF_8));
        int last = 0;
        for (int i = 0; i < 6; i++) {
            last = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/me"))
                    .header("Authorization", bad).build(), HttpResponse.BodyHandlers.ofString()).statusCode();
        }
        assertEquals(429, last);
    }

    @Test
    void oversizedBodiesAreRefused() throws Exception {
        String huge = "CLM*A*1~".repeat(80_000);
        assertEquals(413, call("POST", "/intake/x12", "analyst", huge, "text/plain").statusCode());
    }

    @Test
    void intakeTurnsAPartnerFileIntoCases() throws Exception {
        String file = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/static/samples/northgate-837.x12"))
                .replace("N-0", "API-N-0");
        assertEquals(403, call("POST", "/intake/x12", "approver", file, "text/plain").statusCode());
        HttpResponse<String> r = call("POST", "/intake/x12", "analyst", file, "text/plain");
        assertEquals(200, r.statusCode(), r.body());
        assertTrue(r.body().contains("\"claimsRead\":10"), r.body());
        assertTrue(r.body().contains("CASE-X12-API-N-012"), r.body());

        HttpResponse<String> overview = call("GET", "/desk/overview", "analyst", null);
        assertTrue(overview.body().contains("\"auditIntact\":true"), overview.body());
        assertTrue(call("GET", "/cases/CASE-X12-API-N-009/evidence", "analyst", null).body().contains("PLAN-C"));
    }

    @Test
    void intakeJobRunsInTheBackgroundAndIsIdempotent() throws Exception {
        String file = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/static/samples/northgate-837.x12"))
                .replace("N-0", "JOB-N-0");
        assertEquals(401, call("POST", "/intake/x12/jobs", null, file, "text/plain").statusCode());
        assertEquals(403, call("POST", "/intake/x12/jobs", "approver", file, "text/plain").statusCode());
        assertEquals(400, call("POST", "/intake/x12/jobs", "analyst", "ISA\0", "text/plain").statusCode());
        HttpResponse<String> accepted = call("POST", "/intake/x12/jobs", "analyst", file, "text/plain");
        assertEquals(202, accepted.statusCode(), accepted.body());
        String location = accepted.headers().firstValue("Location").orElseThrow();
        String job = "";
        for (int i = 0; i < 100 && !job.contains("\"state\":\"DONE\""); i++) {
            Thread.sleep(50);
            job = call("GET", location, "analyst", null).body();
        }
        assertTrue(job.contains("\"claimsRead\":10"), job);
        HttpResponse<String> again = call("POST", "/intake/x12/jobs", "analyst", file, "text/plain");
        assertEquals(location, again.headers().firstValue("Location").orElseThrow());
        assertTrue(again.body().contains("\"state\":\"DONE\""), again.body());
        assertEquals(404, call("GET", "/intake/jobs/INTAKE-none", "analyst", null).statusCode());
    }

    @Test
    void metricsNeedTheApproverRole() throws Exception {
        assertEquals(401, call("GET", "/actuator/prometheus", null, null).statusCode());
        assertEquals(403, call("GET", "/actuator/prometheus", "analyst", null).statusCode());
        call("POST", "/cases", "analyst", X001.replace("API-001", "API-M1"));
        HttpResponse<String> m = call("GET", "/actuator/prometheus", "approver", null);
        assertEquals(200, m.statusCode());
        assertTrue(m.body().contains("desk_cases_total"), m.body().lines().filter(l -> l.startsWith("desk")).toList().toString());
    }

    @Test
    void mcpEndpointNeedsAuthAndOffersOnlyReadOnlyTools() throws Exception {
        String init = """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",
                 "capabilities":{},"clientInfo":{"name":"api-test","version":"1"}}}""";
        String accept = "application/json, text/event-stream";
        assertEquals(401, call("POST", "/mcp", null, init, "application/json", "Accept", accept).statusCode());

        HttpResponse<String> ok = call("POST", "/mcp", "analyst", init, "application/json", "Accept", accept);
        assertEquals(200, ok.statusCode(), ok.body());
        assertTrue(ok.body().contains("exception-desk"), ok.body());
        String session = ok.headers().firstValue("Mcp-Session-Id").orElseThrow();
        call("POST", "/mcp", "analyst", "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}",
                "application/json", "Accept", accept, "Mcp-Session-Id", session);
        HttpResponse<String> tools = call("POST", "/mcp", "analyst", "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}",
                "application/json", "Accept", accept, "Mcp-Session-Id", session);
        assertTrue(tools.body().contains("list_pending_cases"), tools.body());
        assertTrue(tools.body().contains("\"readOnlyHint\":true"), tools.body());
        assertFalse(tools.body().matches("(?s).*\"name\":\"(approve|reject|void|submit)[^\"]*\".*"), tools.body());
    }

    @Test
    void badMcpRequestsGetAShortErrorAndNoStackTrace() throws Exception {
        String list = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";
        String accept = "application/json, text/event-stream";
        for (HttpResponse<String> r : java.util.List.of(
                call("POST", "/mcp", "analyst", list, "application/json", "Accept", accept),
                call("POST", "/mcp", "analyst", list, "application/json", "Accept", accept, "Mcp-Session-Id", "unknown"),
                call("POST", "/mcp", "analyst", "{bad", "application/json", "Accept", accept),
                call("POST", "/mcp", "analyst", list, "application/json", "Accept", "text/plain"))) {
            assertTrue(r.statusCode() == 400 || r.statusCode() == 404, r.body());
            assertTrue(r.body().startsWith("{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32"), r.body());
            assertFalse(r.body().contains("stackTrace") || r.body().contains("io.modelcontextprotocol"), r.body());
        }
    }
}
