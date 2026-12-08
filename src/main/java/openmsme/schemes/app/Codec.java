package openmsme.schemes.app;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import openmsme.schemes.domain.Accrual;
import openmsme.schemes.domain.Book;
import openmsme.schemes.domain.ClaimSheet;
import openmsme.schemes.domain.CreditNote;
import openmsme.schemes.domain.Money;
import openmsme.schemes.domain.Reconciliation;
import openmsme.schemes.domain.Sale;
import openmsme.schemes.domain.Scheme;
import openmsme.schemes.domain.Settings;

/**
 * Converts the domain to and from plain maps and lists. Two shapes: the data
 * file holds money as whole minor units; the interface sends and receives it
 * as decimal text in rupees or pesos ("1234.50"), parsed exactly.
 */
final class Codec {

    static final int FORMAT = 1;

    private Codec() {
    }

    // ---------- the data file ----------

    static Map<String, Object> book(Book b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", FORMAT);
        m.put("nextScheme", b.nextScheme());
        m.put("nextNote", b.nextNote());
        Settings cfg = b.settings();
        Map<String, Object> sm = new LinkedHashMap<>();
        sm.put("currency", cfg.currency());
        sm.put("tolerance", cfg.tolerance());
        sm.put("warnDays", cfg.warnDays());
        sm.put("ageDays", cfg.ageDays());
        m.put("settings", sm);
        List<Object> schemes = new ArrayList<>();
        for (Scheme s : b.schemes()) {
            schemes.add(scheme(s));
        }
        m.put("schemes", schemes);
        List<Object> sales = new ArrayList<>();
        for (Sale s : b.sales()) {
            sales.add(sale(s));
        }
        m.put("sales", sales);
        List<Object> notes = new ArrayList<>();
        for (CreditNote n : b.notes()) {
            notes.add(note(n));
        }
        m.put("notes", notes);
        return m;
    }

    static Book book(Map<String, Object> m) {
        if (integer(m, "format", FORMAT) != FORMAT) {
            throw new IllegalArgumentException("unsupported data file format " + m.get("format"));
        }
        Map<String, Object> sm = m.get("settings") == null ? Map.of() : asMap(m.get("settings"));
        Settings cfg = sm.isEmpty() ? Settings.DEFAULT
                : new Settings(str(sm, "currency"), lng(sm, "tolerance"), integer(sm, "warnDays", 15),
                        integer(sm, "ageDays", 60));
        List<Scheme> schemes = new ArrayList<>();
        for (Object o : list(m, "schemes")) {
            schemes.add(scheme(asMap(o)));
        }
        List<Sale> sales = new ArrayList<>();
        for (Object o : list(m, "sales")) {
            sales.add(sale(asMap(o)));
        }
        List<CreditNote> notes = new ArrayList<>();
        for (Object o : list(m, "notes")) {
            notes.add(note(asMap(o)));
        }
        Book b = new Book();
        b.restore(schemes, sales, notes, cfg, integer(m, "nextScheme", 1), integer(m, "nextNote", 1));
        return b;
    }

    static Map<String, Object> scheme(Scheme s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.id());
        m.put("company", s.company());
        m.put("circular", s.circular());
        m.put("name", s.name());
        m.put("from", s.from().toString());
        m.put("to", s.to().toString());
        m.put("claimBy", s.claimBy() == null ? "" : s.claimBy().toString());
        m.put("skus", new ArrayList<Object>(s.skus()));
        m.put("mechanic", s.mechanic().name());
        m.put("basis", s.basis().name());
        m.put("scope", s.scope().name());
        List<Object> slabs = new ArrayList<>();
        for (Scheme.Slab sl : s.slabs()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("from", sl.from());
            x.put("payout", sl.payout().name());
            x.put("rate", sl.rate());
            slabs.add(x);
        }
        m.put("slabs", slabs);
        m.put("buyQty", s.buyQty());
        m.put("freeQty", s.freeQty());
        m.put("freeUnitValue", s.freeUnitValue());
        m.put("cap", s.cap());
        m.put("notes", s.notes());
        List<Object> lods = new ArrayList<>();
        for (Scheme.Lodgement l : s.lodgements()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("claimNo", l.claimNo());
            x.put("date", l.date().toString());
            x.put("amount", l.amount());
            x.put("note", l.note());
            lods.add(x);
        }
        m.put("lodgements", lods);
        m.put("closed", s.closed());
        m.put("closeNote", s.closeNote());
        return m;
    }

    static Scheme scheme(Map<String, Object> m) {
        Scheme s = new Scheme(str(m, "id"));
        List<Scheme.Slab> slabs = new ArrayList<>();
        for (Object o : list(m, "slabs")) {
            Map<String, Object> x = asMap(o);
            slabs.add(new Scheme.Slab(lng(x, "from"), Scheme.Payout.parse(str(x, "payout")), lng(x, "rate")));
        }
        s.setTerms(new Scheme.Terms(str(m, "company"), str(m, "circular"), str(m, "name"), date(m, "from"),
                date(m, "to"), date(m, "claimBy"), strings(m, "skus"), Scheme.Mechanic.parse(str(m, "mechanic")),
                Scheme.Basis.parse(str(m, "basis")), Scheme.Scope.parse(str(m, "scope")), slabs, lng(m, "buyQty"),
                lng(m, "freeQty"), lng(m, "freeUnitValue"), lng(m, "cap"), str(m, "notes")));
        List<Scheme.Lodgement> lods = new ArrayList<>();
        for (Object o : list(m, "lodgements")) {
            Map<String, Object> x = asMap(o);
            lods.add(new Scheme.Lodgement(str(x, "claimNo"), date(x, "date"), lng(x, "amount"), str(x, "note")));
        }
        Book.restoreClaims(s, lods, bool(m, "closed"), str(m, "closeNote"));
        return s;
    }

    static Map<String, Object> sale(Sale s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("invoiceNo", s.invoiceNo());
        m.put("date", s.date().toString());
        m.put("retailer", s.retailer());
        m.put("returnOf", s.returnOf());
        List<Object> lines = new ArrayList<>();
        for (Sale.Line l : s.lines()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("sku", l.sku());
            x.put("qty", l.qty());
            x.put("value", l.value());
            lines.add(x);
        }
        m.put("lines", lines);
        return m;
    }

    static Sale sale(Map<String, Object> m) {
        List<Sale.Line> lines = new ArrayList<>();
        for (Object o : list(m, "lines")) {
            Map<String, Object> x = asMap(o);
            lines.add(new Sale.Line(str(x, "sku"), lng(x, "qty"), lng(x, "value")));
        }
        return new Sale(str(m, "invoiceNo"), date(m, "date"), str(m, "retailer"), str(m, "returnOf"), lines);
    }

    static Map<String, Object> note(CreditNote n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.id());
        m.put("company", n.company());
        m.put("number", n.number());
        m.put("date", n.date().toString());
        m.put("kind", n.kind().name());
        m.put("taxable", n.taxable());
        m.put("tax", n.tax());
        List<Object> al = new ArrayList<>();
        for (CreditNote.Allocation a : n.allocations()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("schemeId", a.schemeId());
            x.put("amount", a.amount());
            al.add(x);
        }
        m.put("allocations", al);
        m.put("note", n.note());
        return m;
    }

    static CreditNote note(Map<String, Object> m) {
        List<CreditNote.Allocation> al = new ArrayList<>();
        for (Object o : list(m, "allocations")) {
            Map<String, Object> x = asMap(o);
            al.add(new CreditNote.Allocation(str(x, "schemeId"), lng(x, "amount")));
        }
        return new CreditNote(str(m, "id"), str(m, "company"), str(m, "number"), date(m, "date"),
                CreditNote.Kind.parse(str(m, "kind")), lng(m, "taxable"), lng(m, "tax"), al, str(m, "note"));
    }

    // ---------- input from the interface ----------

    static Scheme.Terms termsInput(Map<String, Object> m) {
        Scheme.Mechanic mech = Scheme.Mechanic.parse(str(m, "mechanic"));
        Scheme.Basis basis = Scheme.Basis.parse(str(m, "basis"));
        List<Scheme.Slab> slabs = new ArrayList<>();
        if (mech == Scheme.Mechanic.SLAB) {
            int n = 0;
            for (Object o : list(m, "slabs")) {
                Map<String, Object> x = asMap(o);
                n++;
                if (str(x, "from").isBlank() && str(x, "rate").isBlank()) {
                    continue;
                }
                String f = "slab " + n;
                long from = basis == Scheme.Basis.UNITS ? Money.parseUnits(str(x, "from"), f + " threshold")
                        : Money.parse(str(x, "from"), f + " threshold");
                Scheme.Payout p = Scheme.Payout.parse(str(x, "payout"));
                long rate = p == Scheme.Payout.PERCENT ? Money.parseRate(str(x, "rate"), f + " rate")
                        : Money.parse(str(x, "rate"), f + " amount");
                slabs.add(new Scheme.Slab(from, p, rate));
            }
        }
        boolean bxgy = mech == Scheme.Mechanic.BUY_X_GET_Y;
        List<String> skus = new ArrayList<>();
        for (String s : str(m, "skus").split("[,\\s]+")) {
            skus.add(s);
        }
        return new Scheme.Terms(str(m, "company"), str(m, "circular"), str(m, "name"), date(m, "from"),
                date(m, "to"), date(m, "claimBy"), skus, mech, basis, Scheme.Scope.parse(str(m, "scope")), slabs,
                bxgy ? Money.parseUnits(str(m, "buyQty"), "buy quantity (X)") : 0,
                bxgy ? Money.parseUnits(str(m, "freeQty"), "free quantity (Y)") : 0,
                bxgy ? Money.parse(str(m, "freeUnitValue"), "value per free unit") : 0,
                optMoney(m, "cap", "cap"), str(m, "notes"));
    }

    static Sale saleInput(Map<String, Object> m) {
        List<Sale.Line> lines = new ArrayList<>();
        int n = 0;
        for (Object o : list(m, "lines")) {
            Map<String, Object> x = asMap(o);
            n++;
            if (str(x, "sku").isBlank() && str(x, "qty").isBlank() && str(x, "value").isBlank()) {
                continue;
            }
            lines.add(new Sale.Line(str(x, "sku"), Money.parseUnits(str(x, "qty"), "line " + n + " quantity"),
                    Money.parse(str(x, "value"), "line " + n + " value")));
        }
        return new Sale(str(m, "invoiceNo"), date(m, "date"), str(m, "retailer"), str(m, "returnOf"), lines);
    }

    static List<CreditNote.Allocation> allocationsInput(Map<String, Object> m) {
        List<CreditNote.Allocation> al = new ArrayList<>();
        for (Object o : list(m, "allocations")) {
            Map<String, Object> x = asMap(o);
            if (str(x, "schemeId").isBlank() && str(x, "amount").isBlank()) {
                continue;
            }
            al.add(new CreditNote.Allocation(str(x, "schemeId"), Money.parse(str(x, "amount"), "allocation to " + str(x, "schemeId"))));
        }
        return al;
    }

    static Settings settingsInput(Map<String, Object> m) {
        return new Settings(str(m, "currency"), optMoney(m, "tolerance", "tolerance"),
                integer(m, "warnDays", 15), integer(m, "ageDays", 60));
    }

    static long optMoney(Map<String, Object> m, String k, String field) {
        String v = str(m, k);
        return v.isBlank() ? 0 : Money.parse(v, field);
    }

    // ---------- views for the interface ----------

    static String major(long minor) {
        return BigDecimal.valueOf(minor, 2).toPlainString();
    }

    static Map<String, Object> summary(Reconciliation.View v, String cur) {
        Scheme s = v.scheme();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.id());
        m.put("company", s.company());
        m.put("circular", s.circular());
        m.put("name", s.name());
        m.put("from", s.from().toString());
        m.put("to", s.to().toString());
        m.put("claimBy", s.claimBy() == null ? "" : s.claimBy().toString());
        m.put("status", v.status().name());
        m.put("statusLabel", v.status().label());
        m.put("accrued", Money.show(v.accrual().total(), cur));
        m.put("lodged", Money.show(v.lodged(), cur));
        m.put("settled", Money.show(v.settled(), cur));
        m.put("unlodged", Money.show(v.unlodged(), cur));
        m.put("shortfall", Money.show(v.shortfall(), cur));
        int bad = 0;
        for (Reconciliation.Finding f : v.findings()) {
            if (f.level() == Reconciliation.Finding.Level.BAD) {
                bad++;
            }
        }
        m.put("bad", bad);
        m.put("warn", v.findings().size() - bad);
        return m;
    }

    static Map<String, Object> view(Reconciliation.View v, String cur) {
        Scheme s = v.scheme();
        Map<String, Object> m = summary(v, cur);
        // The terms as the form shows them, in rupees/pesos and per cent.
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("company", s.company());
        t.put("circular", s.circular());
        t.put("name", s.name());
        t.put("from", s.from().toString());
        t.put("to", s.to().toString());
        t.put("claimBy", s.claimBy() == null ? "" : s.claimBy().toString());
        t.put("skus", String.join(", ", s.skus()));
        t.put("mechanic", s.mechanic().name());
        t.put("basis", s.basis().name());
        t.put("scope", s.scope().name());
        List<Object> slabs = new ArrayList<>();
        for (Scheme.Slab sl : s.slabs()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("from", s.basis() == Scheme.Basis.UNITS ? Long.toString(sl.from()) : major(sl.from()));
            x.put("payout", sl.payout().name());
            x.put("rate", sl.payout() == Scheme.Payout.PERCENT
                    ? BigDecimal.valueOf(sl.rate(), 2).stripTrailingZeros().toPlainString() : major(sl.rate()));
            slabs.add(x);
        }
        t.put("slabs", slabs);
        t.put("buyQty", s.buyQty() == 0 ? "" : Long.toString(s.buyQty()));
        t.put("freeQty", s.freeQty() == 0 ? "" : Long.toString(s.freeQty()));
        t.put("freeUnitValue", s.freeUnitValue() == 0 ? "" : major(s.freeUnitValue()));
        t.put("cap", s.cap() == 0 ? "" : major(s.cap()));
        t.put("notes", s.notes());
        m.put("terms", t);
        m.put("termsText", ClaimSheet.terms(s, cur));
        m.put("scope", s.scope().name());
        m.put("closed", s.closed());
        m.put("closeNote", s.closeNote());
        m.put("gross", Money.show(v.accrual().gross(), cur));
        m.put("capped", v.accrual().capped());
        m.put("openToLodge", v.unlodged() == 0 ? "" : major(v.unlodged()));
        List<Object> lines = new ArrayList<>();
        for (Accrual.Line l : v.accrual().lines()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("label", l.label());
            x.put("date", l.date() == null ? "" : l.date().toString());
            x.put("units", l.units());
            x.put("value", Money.show(l.value(), cur));
            x.put("earned", ClaimSheet.earned(s, l));
            x.put("amount", Money.show(l.amount(), cur));
            String next = "";
            if (l.toNext() > 0) {
                boolean money = s.mechanic() == Scheme.Mechanic.SLAB && s.basis() == Scheme.Basis.VALUE;
                next = (money ? Money.show(l.toNext(), cur) : l.toNext() + " units") + " to the next "
                        + (s.mechanic() == Scheme.Mechanic.SLAB ? "slab" : "free set");
            }
            x.put("toNext", next);
            lines.add(x);
        }
        m.put("lines", lines);
        List<Object> lods = new ArrayList<>();
        for (Scheme.Lodgement l : s.lodgements()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("claimNo", l.claimNo());
            x.put("date", l.date().toString());
            x.put("amount", Money.show(l.amount(), cur));
            x.put("note", l.note());
            lods.add(x);
        }
        m.put("lodgements", lods);
        List<Object> sets = new ArrayList<>();
        for (Reconciliation.Settlement st : v.settlements()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("noteId", st.noteId());
            x.put("number", st.number());
            x.put("date", st.date().toString());
            x.put("amount", Money.show(st.amount(), cur));
            sets.add(x);
        }
        m.put("settlements", sets);
        List<Object> fs = new ArrayList<>();
        for (Reconciliation.Finding f : v.findings()) {
            fs.add(Map.of("level", f.level().name(), "message", f.message()));
        }
        m.put("findings", fs);
        return m;
    }

    static Map<String, Object> noteView(CreditNote n, String cur) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.id());
        m.put("company", n.company());
        m.put("number", n.number());
        m.put("date", n.date().toString());
        m.put("kind", n.kind().name());
        m.put("taxable", major(n.taxable()));
        m.put("tax", major(n.tax()));
        m.put("taxableShown", Money.show(n.taxable(), cur));
        m.put("taxShown", Money.show(n.tax(), cur));
        m.put("unallocated", Money.show(n.unallocated(), cur));
        m.put("unallocatedMinor", n.unallocated());
        List<Object> al = new ArrayList<>();
        for (CreditNote.Allocation a : n.allocations()) {
            al.add(Map.of("schemeId", a.schemeId(), "amount", major(a.amount())));
        }
        m.put("allocations", al);
        m.put("note", n.note());
        return m;
    }

    static Map<String, Object> saleView(Sale s, String cur) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("invoiceNo", s.invoiceNo());
        m.put("date", s.date().toString());
        m.put("retailer", s.retailer());
        m.put("returnOf", s.returnOf());
        long units = 0;
        long value = 0;
        List<Object> skus = new ArrayList<>();
        for (Sale.Line l : s.lines()) {
            units += l.qty();
            value += l.value();
            if (!skus.contains(l.sku())) {
                skus.add(l.sku());
            }
        }
        m.put("units", units);
        m.put("value", Money.show(value, cur));
        m.put("skus", skus);
        return m;
    }

    // ---------- field helpers ----------

    @SuppressWarnings("unchecked")
    static Map<String, Object> asMap(Object o) {
        if (o instanceof Map) {
            return (Map<String, Object>) o;
        }
        throw new IllegalArgumentException("expected a JSON object");
    }

    static List<Object> list(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) {
            return List.of();
        }
        if (v instanceof List<?> l) {
            return new ArrayList<>(l);
        }
        throw new IllegalArgumentException(k + " must be a list");
    }

    static List<String> strings(Map<String, Object> m, String k) {
        List<String> out = new ArrayList<>();
        for (Object o : list(m, k)) {
            out.add(String.valueOf(o));
        }
        return out;
    }

    static String str(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) {
            return "";
        }
        if (v instanceof String s) {
            return s;
        }
        if (v instanceof BigDecimal || v instanceof Boolean) {
            return v.toString();
        }
        throw new IllegalArgumentException(k + " must be text");
    }

    static boolean bool(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) {
            return false;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException(k + " must be true or false");
    }

    static long lng(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) {
            return 0;
        }
        try {
            if (v instanceof BigDecimal d) {
                return d.longValueExact();
            }
        } catch (ArithmeticException e) {
            // fall through
        }
        throw new IllegalArgumentException(k + " must be a whole number");
    }

    static int integer(Map<String, Object> m, String k, int fallback) {
        Object v = m.get(k);
        if (v == null || (v instanceof String s && s.isBlank())) {
            return fallback;
        }
        try {
            if (v instanceof BigDecimal d) {
                return d.intValueExact();
            }
            if (v instanceof String s) {
                return Integer.parseInt(s.trim());
            }
        } catch (ArithmeticException | NumberFormatException e) {
            // fall through to the error below
        }
        throw new IllegalArgumentException(k + " must be a whole number");
    }

    static LocalDate date(Map<String, Object> m, String k) {
        String s = str(m, k).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(k + " \"" + s + "\" is not a date (use YYYY-MM-DD)");
        }
    }
}
