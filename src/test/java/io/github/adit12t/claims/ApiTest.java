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
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End to end over HTTP: roles, separation of duties and the audit chain, on the real Spring context. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "claims.users.analyst-password=test-analyst",
        "claims.users.approver-password=test-approver",
        "claims.users.lead-password=test-lead"})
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
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (user != null) {
            String token = user + ":test-" + user;
            b.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(token.getBytes(StandardCharsets.UTF_8)));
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
        assertEquals(400, call("POST", "/cases", "analyst", X001.replace("90.00", "-1")).statusCode());
    }
}
