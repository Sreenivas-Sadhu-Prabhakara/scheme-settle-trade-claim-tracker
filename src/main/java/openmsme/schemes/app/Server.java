package openmsme.schemes.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import openmsme.schemes.domain.ClaimSheet;
import openmsme.schemes.domain.CreditNote;
import openmsme.schemes.domain.Money;
import openmsme.schemes.domain.Reconciliation;
import openmsme.schemes.domain.Sale;
import openmsme.schemes.domain.SalesCsv;
import openmsme.schemes.domain.Scheme;
import openmsme.schemes.domain.Settings;

/**
 * The local web interface and its JSON API, on the JDK's built-in HTTP server.
 * Same-origin only: the interface is served from the jar's resources and talks
 * to /api on the same loopback address. No outbound request of any kind.
 */
final class Server {

    // Room for a month of sales exported as CSV.
    private static final int MAX_BODY = 16 << 20;

    private final Store store;
    private final Clock clock;
    private final HttpServer http;

    Server(Store store, Clock clock, InetSocketAddress addr) throws IOException {
        this.store = store;
        this.clock = clock;
        this.http = HttpServer.create(addr, 0);
        http.createContext("/api/", this::api);
        http.createContext("/", this::asset);
    }

    void start() {
        http.start();
    }

    void stop() {
        http.stop(0);
    }

    InetSocketAddress address() {
        return http.getAddress();
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    // ---------- static files ----------

    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8", "css", "text/css; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "svg", "image/svg+xml");

    private void asset(HttpExchange ex) throws IOException {
        try (ex) {
            if (!"GET".equals(ex.getRequestMethod()) && !"HEAD".equals(ex.getRequestMethod())) {
                send(ex, 405, "text/plain; charset=utf-8", "method not allowed");
                return;
            }
            String p = ex.getRequestURI().getPath();
            if (p.equals("/")) {
                p = "/index.html";
            }
            // Only plain names under web/ are served; nothing with .. or a backslash.
            if (p.contains("..") || p.contains("\\") || !p.matches("/[A-Za-z0-9_./-]+")) {
                send(ex, 404, "text/plain; charset=utf-8", "not found");
                return;
            }
            String ext = p.substring(p.lastIndexOf('.') + 1);
            String type = TYPES.get(ext);
            try (InputStream in = Server.class.getResourceAsStream("/web" + p)) {
                if (in == null || type == null) {
                    send(ex, 404, "text/plain; charset=utf-8", "not found");
                    return;
                }
                send(ex, 200, type, in.readAllBytes());
            }
        }
    }

    // ---------- API ----------

    private void api(HttpExchange ex) throws IOException {
        try (ex) {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            Map<String, String> q = query(ex.getRequestURI().getRawQuery());
            try {
                if (!"GET".equals(method) && !sameOrigin(ex)) {
                    sendError(ex, 403, "cross-origin request refused");
                    return;
                }
                route(ex, method, path, q);
            } catch (IllegalArgumentException e) {
                sendError(ex, 400, e.getMessage());
            } catch (ArithmeticException e) {
                sendError(ex, 400, "a number is too large");
            } catch (IllegalStateException e) {
                sendError(ex, 409, e.getMessage());
            }
        }
    }

    private void route(HttpExchange ex, String method, String path, Map<String, String> q) throws IOException {
        String key = method + " " + path;
        String id = q.getOrDefault("id", "");
        switch (key) {
            case "GET /api/state" -> sendJson(ex, 200, state());
            case "GET /api/scheme" -> sendJson(ex, 200, view(id));
            case "POST /api/scheme" -> {
                Scheme.Terms t = Codec.termsInput(body(ex));
                String nid = store.write(b -> b.addScheme(t).id());
                sendJson(ex, 200, view(nid));
            }
            case "PUT /api/scheme" -> {
                Scheme.Terms t = Codec.termsInput(body(ex));
                store.update(b -> b.updateScheme(id, t));
                sendJson(ex, 200, view(id));
            }
            case "DELETE /api/scheme" -> {
                store.update(b -> b.deleteScheme(id));
                sendJson(ex, 200, Map.of("deleted", id));
            }
            case "POST /api/lodge" -> {
                Map<String, Object> b = body(ex);
                String amt = Codec.str(b, "amount");
                Long amount = amt.isBlank() ? null : Money.parse(amt, "claim amount");
                LocalDate on = Codec.date(b, "date");
                store.update(book -> book.lodge(id, Codec.str(b, "claimNo"), on, amount, Codec.str(b, "note"), today()));
                sendJson(ex, 200, view(id));
            }
            case "DELETE /api/lodge" -> {
                store.update(b -> b.removeLodgement(id, q.getOrDefault("claim", "")));
                sendJson(ex, 200, view(id));
            }
            case "POST /api/close" -> {
                String note = Codec.str(body(ex), "note");
                store.update(b -> b.close(id, note));
                sendJson(ex, 200, view(id));
            }
            case "POST /api/reopen" -> {
                store.update(b -> b.reopen(id));
                sendJson(ex, 200, view(id));
            }
            case "POST /api/sale" -> {
                Sale s = Codec.saleInput(body(ex));
                store.update(b -> b.postSale(s));
                sendJson(ex, 200, Map.of("posted", 1));
            }
            case "POST /api/sales-csv" -> {
                List<Sale> batch = SalesCsv.parse(Codec.str(body(ex), "csv"));
                int n = store.write(b -> b.postAll(batch));
                sendJson(ex, 200, Map.of("posted", n));
            }
            case "DELETE /api/sale" -> {
                store.update(b -> b.deleteSale(q.getOrDefault("invoice", "")));
                sendJson(ex, 200, Map.of("deleted", q.getOrDefault("invoice", "")));
            }
            case "POST /api/note", "PUT /api/note" -> {
                Map<String, Object> b = body(ex);
                List<CreditNote.Allocation> al = Codec.allocationsInput(b);
                long taxable = Money.parse(Codec.str(b, "taxable"), "value before tax");
                long tax = Codec.optMoney(b, "tax", "tax");
                CreditNote.Kind kind = CreditNote.Kind.parse(Codec.str(b, "kind"));
                LocalDate on = Codec.date(b, "date");
                if (method.equals("POST")) {
                    store.update(book -> book.addNote(Codec.str(b, "company"), Codec.str(b, "number"), on, kind,
                            taxable, tax, al, Codec.str(b, "note")));
                } else {
                    store.update(book -> book.updateNote(id, Codec.str(b, "company"), Codec.str(b, "number"), on,
                            kind, taxable, tax, al, Codec.str(b, "note")));
                }
                sendJson(ex, 200, state());
            }
            case "DELETE /api/note" -> {
                store.update(b -> b.deleteNote(id));
                sendJson(ex, 200, state());
            }
            case "PUT /api/settings" -> {
                Settings s = Codec.settingsInput(body(ex));
                store.update(b -> b.setSettings(s));
                sendJson(ex, 200, state());
            }
            case "GET /api/claim.html" -> {
                String html = store.read(b -> ClaimSheet.html(b.view(id, today()), b.settings().currency(), today()));
                send(ex, 200, "text/html; charset=utf-8", html);
            }
            case "GET /api/claim.csv" -> {
                String csv = store.read(b -> ClaimSheet.csv(b.view(id, today()), b.settings().currency()));
                attach(ex, "claim-" + id.replaceAll("[^A-Za-z0-9]", "") + ".csv");
                send(ex, 200, "text/csv; charset=utf-8", csv);
            }
            case "GET /api/register.csv" -> {
                String csv = store.read(b -> ClaimSheet.register(b.views(today())));
                attach(ex, "scheme-register-" + today() + ".csv");
                send(ex, 200, "text/csv; charset=utf-8", csv);
            }
            default -> sendError(ex, 404, "no such endpoint: " + key);
        }
    }

    private static void attach(HttpExchange ex, String name) {
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + name + "\"");
    }

    private Map<String, Object> state() {
        return store.read(b -> {
            String cur = b.settings().currency();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("today", today().toString());
            m.put("dataFile", store.path().toString());
            Settings cfg = b.settings();
            m.put("settings", Map.of("currency", cfg.currency(), "tolerance", Codec.major(cfg.tolerance()),
                    "warnDays", cfg.warnDays(), "ageDays", cfg.ageDays()));
            m.put("symbol", Money.symbol(cur));
            List<Reconciliation.View> views = b.views(today());
            List<Object> schemes = new ArrayList<>();
            for (Reconciliation.View v : views) {
                schemes.add(Codec.summary(v, cur));
            }
            m.put("schemes", schemes);
            Reconciliation.Totals t = Reconciliation.Totals.of(views);
            long unallocated = 0;
            List<Object> notes = new ArrayList<>();
            for (CreditNote n : b.notes()) {
                notes.add(Codec.noteView(n, cur));
                unallocated += n.unallocated();
            }
            m.put("notes", notes);
            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("accrued", Money.show(t.accrued(), cur));
            tm.put("lodged", Money.show(t.lodged(), cur));
            tm.put("settled", Money.show(t.settled(), cur));
            tm.put("unlodged", Money.show(t.unlodged(), cur));
            tm.put("shortfall", Money.show(t.shortfall(), cur));
            tm.put("unallocated", Money.show(unallocated, cur));
            m.put("totals", tm);
            List<Sale> recent = new ArrayList<>(b.sales());
            recent.sort((x, y) -> y.date().compareTo(x.date()));
            List<Object> sales = new ArrayList<>();
            for (Sale s : recent.subList(0, Math.min(RECENT, recent.size()))) {
                sales.add(Codec.saleView(s, cur));
            }
            m.put("sales", sales);
            m.put("salesCount", b.sales().size());
            return m;
        });
    }

    private static final int RECENT = 100;

    private Map<String, Object> view(String id) {
        return store.read(b -> Codec.view(b.view(id, today()), b.settings().currency()));
    }

    // A page on another site could otherwise POST to this loopback port from the owner's browser.
    private static boolean sameOrigin(HttpExchange ex) {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        String host = ex.getRequestHeaders().getFirst("Host");
        if (origin == null) {
            return true;
        }
        return host != null && (origin.equals("http://" + host) || origin.equals("https://" + host));
    }

    private static Map<String, Object> body(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BODY) {
                    throw new IllegalArgumentException("request body too large");
                }
            }
            String s = out.toString(StandardCharsets.UTF_8);
            return s.isBlank() ? new HashMap<>() : Json.parseObject(s);
        }
    }

    static Map<String, String> query(String raw) {
        Map<String, String> q = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return q;
        }
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            String k = eq < 0 ? part : part.substring(0, eq);
            String v = eq < 0 ? "" : part.substring(eq + 1);
            q.put(URLDecoder.decode(k, StandardCharsets.UTF_8), URLDecoder.decode(v, StandardCharsets.UTF_8));
        }
        return q;
    }

    private static void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        send(ex, status, "application/json; charset=utf-8", Json.write(body));
    }

    private static void sendError(HttpExchange ex, int status, String message) throws IOException {
        sendJson(ex, status, Map.of("error", message == null ? "error" : message));
    }

    private static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        send(ex, status, type, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        var h = ex.getResponseHeaders();
        h.set("Content-Type", type);
        h.set("X-Content-Type-Options", "nosniff");
        h.set("Referrer-Policy", "no-referrer");
        h.set("Cache-Control", "no-store");
        h.set("X-Frame-Options", "DENY");
        boolean head = "HEAD".equals(ex.getRequestMethod());
        ex.sendResponseHeaders(status, head ? -1 : body.length);
        if (!head) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
    }
}
