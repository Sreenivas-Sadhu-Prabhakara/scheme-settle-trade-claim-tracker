package openmsme.schemes.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerTest {

    @TempDir
    Path dir;

    private Server server;
    private String base;
    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void start() throws IOException {
        Clock clock = Clock.fixed(Instant.parse("2026-11-10T06:00:00Z"), ZoneOffset.UTC);
        server = new Server(Store.open(dir.resolve("data.json")), clock, new InetSocketAddress("127.0.0.1", 0));
        server.start();
        base = "http://127.0.0.1:" + server.address().getPort();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private HttpResponse<String> call(String method, String path, String body) throws Exception {
        HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(base + path));
        r.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(r.build(), HttpResponse.BodyHandlers.ofString());
    }

    private Map<String, Object> ok(String method, String path, String body) throws Exception {
        HttpResponse<String> r = call(method, path, body);
        assertEquals(200, r.statusCode(), r.body());
        return Json.parseObject(r.body());
    }

    @Test
    void servesTheInterface() throws Exception {
        HttpResponse<String> r = call("GET", "/", null);
        assertEquals(200, r.statusCode());
        assertTrue(r.body().contains("<title>Scheme Settle"));
        assertEquals(200, call("GET", "/assets/app.js", null).statusCode());
        assertEquals(404, call("GET", "/../pom.xml", null).statusCode());
    }

    @Test
    void schemeSalesClaimAndSettlementEndToEnd() throws Exception {
        Map<String, Object> v = ok("POST", "/api/scheme", "{\"company\":\"Colgate\",\"circular\":\"CIR-9\",\"name\":\"Oct push\","
                + "\"from\":\"2026-10-01\",\"to\":\"2026-10-31\",\"claimBy\":\"2026-11-30\",\"skus\":\"CLG-*\","
                + "\"mechanic\":\"SLAB\",\"basis\":\"VALUE\",\"scope\":\"INVOICE\","
                + "\"slabs\":[{\"from\":\"10000\",\"payout\":\"PERCENT\",\"rate\":\"2.5\"},{\"from\":\"\",\"rate\":\"\"}]}");
        assertEquals("S1", v.get("id"));
        assertEquals("2.5", ((Map<?, ?>) ((List<?>) ((Map<?, ?>) v.get("terms")).get("slabs")).get(0)).get("rate"));

        ok("POST", "/api/sale", "{\"invoiceNo\":\"INV-1\",\"date\":\"2026-10-05\",\"retailer\":\"Sri Ganesh\","
                + "\"lines\":[{\"sku\":\"clg-paste\",\"qty\":\"100\",\"value\":\"12000\"}]}");
        Map<String, Object> csv = ok("POST", "/api/sales-csv", Json.write(Map.of("csv",
                "invoice,date,retailer,sku,qty,value\nINV-2,2026-10-06,Lakshmi,CLG-PASTE,50,\"4,000\"\n")));
        assertEquals("1", String.valueOf(csv.get("posted")));

        v = ok("GET", "/api/scheme?id=S1", null);
        assertEquals("TO_LODGE", v.get("status"));
        assertEquals("₹300.00", v.get("accrued"));
        assertEquals("300.00", v.get("openToLodge"));

        assertEquals(400, call("POST", "/api/lodge?id=S1", "{\"claimNo\":\"C1\",\"date\":\"2026-11-02\",\"amount\":\"300.01\"}").statusCode());
        ok("POST", "/api/lodge?id=S1", "{\"claimNo\":\"C1\",\"date\":\"2026-11-02\"}");
        ok("POST", "/api/note", "{\"company\":\"Colgate\",\"number\":\"CN-1\",\"date\":\"2026-11-09\",\"kind\":\"TAX\","
                + "\"taxable\":\"500\",\"tax\":\"90\",\"allocations\":[{\"schemeId\":\"S1\",\"amount\":\"250\"}]}");

        v = ok("GET", "/api/scheme?id=S1", null);
        assertEquals("SHORT", v.get("status"));
        assertEquals("₹50.00", v.get("shortfall"));

        Map<String, Object> state = ok("GET", "/api/state", null);
        assertEquals("₹250.00", ((Map<?, ?>) state.get("totals")).get("unallocated"));

        HttpResponse<String> sheet = call("GET", "/api/claim.html?id=S1", null);
        assertTrue(sheet.body().contains("INV-1 · Sri Ganesh"));
        HttpResponse<String> reg = call("GET", "/api/register.csv", null);
        assertTrue(reg.body().contains("Short-settled,300.00,300.00,250.00,0.00,50.00"), reg.body());
        assertTrue(reg.headers().firstValue("Content-Disposition").orElse("").contains("scheme-register-2026-11-10.csv"));
    }

    @Test
    void badInputIsA400AndConflictsA409() throws Exception {
        assertEquals(400, call("POST", "/api/sale", "{\"invoiceNo\":\"X\"}").statusCode());
        assertEquals(400, call("POST", "/api/scheme", "{not json").statusCode());
        assertEquals(404, call("GET", "/api/nothing", null).statusCode());
        ok("POST", "/api/scheme", "{\"company\":\"Dabur\",\"name\":\"QPS\",\"from\":\"2026-10-01\",\"to\":\"2026-10-31\","
                + "\"skus\":\"DB-1\",\"mechanic\":\"BUY_X_GET_Y\",\"scope\":\"RETAILER\",\"buyQty\":\"12\",\"freeQty\":\"1\","
                + "\"freeUnitValue\":\"45\"}");
        ok("POST", "/api/sale", "{\"invoiceNo\":\"I1\",\"date\":\"2026-10-05\",\"retailer\":\"A\","
                + "\"lines\":[{\"sku\":\"DB-1\",\"qty\":\"24\",\"value\":\"2400\"}]}");
        ok("POST", "/api/lodge?id=S1", "{\"claimNo\":\"C1\",\"date\":\"2026-11-01\"}");
        assertEquals(409, call("DELETE", "/api/scheme?id=S1", null).statusCode());
    }

    @Test
    void refusesCrossOriginWrites() throws Exception {
        HttpRequest r = HttpRequest.newBuilder(URI.create(base + "/api/settings"))
                .header("Origin", "https://evil.example")
                .PUT(HttpRequest.BodyPublishers.ofString("{\"currency\":\"PHP\"}")).build();
        assertEquals(403, client.send(r, HttpResponse.BodyHandlers.ofString()).statusCode());
    }
}
