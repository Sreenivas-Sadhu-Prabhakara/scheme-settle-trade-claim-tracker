package openmsme.schemes.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Works out what a scheme has earned from the sales posted so far. It is a pure
 * function of the scheme and the sales, so the accrual is always recomputed and
 * can never drift from the invoices behind it.
 *
 * <p>A sale counts if its invoice date falls inside the scheme's validity. A
 * return counts against the invoice it reverses — in that invoice's group and
 * period — even when the return itself is dated after the scheme ended.
 */
public final class Accrual {

    private Accrual() {
    }

    /**
     * One group the scheme is evaluated over: an invoice, a retailer, or the distributor.
     *
     * @param slab    index into the scheme's slabs of the slab reached, or -1 for none (always -1 for buy-X-get-Y)
     * @param free    free units earned (buy-X-get-Y only)
     * @param toNext  how far below the next slab (units or minor units of value), or units to the next free set; 0 at the top
     */
    public record Line(String key, String label, LocalDate date, long units, long value, int slab, long free,
                       long amount, long toNext) {
    }

    /**
     * @param gross  the sum of the lines
     * @param total  the claim after the scheme's cap
     */
    public record Result(List<Line> lines, long gross, long total, boolean capped) {
        public int earning() {
            int n = 0;
            for (Line l : lines) {
                if (l.amount() > 0) {
                    n++;
                }
            }
            return n;
        }
    }

    private static final class Group {
        final String key;
        final String label;
        final LocalDate date;
        long units;
        long value;

        Group(String key, String label, LocalDate date) {
            this.key = key;
            this.label = label;
            this.date = date;
        }
    }

    public static Result compute(Scheme s, Collection<Sale> sales) {
        Map<String, Sale> byNo = new HashMap<>();
        for (Sale sale : sales) {
            if (!sale.isReturn()) {
                byNo.put(sale.invoiceNo().toUpperCase(Locale.ROOT), sale);
            }
        }
        Map<String, Group> groups = new LinkedHashMap<>();
        for (Sale sale : sales) {
            Sale original = sale.isReturn() ? byNo.get(sale.returnOf().toUpperCase(Locale.ROOT)) : sale;
            if (original == null || !s.runs(original.date())) {
                continue;
            }
            long sign = sale.isReturn() ? -1 : 1;
            Group g = null;
            for (Sale.Line l : sale.lines()) {
                if (!s.covers(l.sku())) {
                    continue;
                }
                if (g == null) {
                    g = group(groups, s.scope(), original);
                }
                g.units = Math.addExact(g.units, sign * l.qty());
                g.value = Math.addExact(g.value, sign * l.value());
            }
        }
        List<Group> ordered = new ArrayList<>(groups.values());
        if (s.scope() == Scheme.Scope.INVOICE) {
            ordered.sort(Comparator.comparing((Group g) -> g.date).thenComparing(g -> g.label));
        } else {
            ordered.sort(Comparator.comparing((Group g) -> g.label.toUpperCase(Locale.ROOT)));
        }
        List<Line> lines = new ArrayList<>();
        long gross = 0;
        for (Group g : ordered) {
            Line l = evaluate(s, g.key, g.label, g.date, Math.max(0, g.units), Math.max(0, g.value));
            lines.add(l);
            gross = Math.addExact(gross, l.amount());
        }
        boolean capped = s.cap() > 0 && gross > s.cap();
        return new Result(List.copyOf(lines), gross, capped ? s.cap() : gross, capped);
    }

    private static Group group(Map<String, Group> groups, Scheme.Scope scope, Sale original) {
        String key;
        String label;
        LocalDate date = null;
        switch (scope) {
            case INVOICE -> {
                key = original.invoiceNo().toUpperCase(Locale.ROOT);
                label = original.invoiceNo() + " · " + original.retailer();
                date = original.date();
            }
            case RETAILER -> {
                key = original.retailer().toUpperCase(Locale.ROOT);
                label = original.retailer();
            }
            default -> {
                key = "ALL";
                label = "All eligible sales";
            }
        }
        LocalDate d = date;
        return groups.computeIfAbsent(key, k -> new Group(k, label, d));
    }

    /** Evaluates one group's net units and value against the scheme. Public so the rules can be tested alone. */
    public static Line evaluate(Scheme s, String key, String label, LocalDate date, long units, long value) {
        if (s.mechanic() == Scheme.Mechanic.BUY_X_GET_Y) {
            long sets = units / s.buyQty();
            long free = Math.multiplyExact(sets, s.freeQty());
            long amount = Math.multiplyExact(free, s.freeUnitValue());
            long toNext = s.buyQty() - units % s.buyQty();
            return new Line(key, label, date, units, value, -1, free, amount, toNext);
        }
        long achieved = s.basis() == Scheme.Basis.UNITS ? units : value;
        List<Scheme.Slab> slabs = s.slabs();
        int hit = -1;
        for (int i = 0; i < slabs.size(); i++) {
            if (achieved >= slabs.get(i).from()) {
                hit = i;
            }
        }
        long toNext = hit + 1 < slabs.size() ? slabs.get(hit + 1).from() - achieved : 0;
        long amount = 0;
        if (hit >= 0) {
            Scheme.Slab sl = slabs.get(hit);
            amount = switch (sl.payout()) {
                case PERCENT -> Money.percentOf(value, (int) sl.rate());
                case PER_UNIT -> Math.multiplyExact(units, sl.rate());
                case FLAT -> sl.rate();
            };
        }
        return new Line(key, label, date, units, value, hit, 0, amount, toNext);
    }
}
