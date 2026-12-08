package openmsme.schemes.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One company scheme as its circular describes it: who issued it, which SKUs it
 * covers, its validity, how the claim is earned, and the claims lodged against it.
 */
public final class Scheme {

    /** How the claim is earned. */
    public enum Mechanic {
        /** The highest slab reached applies to the whole quantity or value. */
        SLAB,
        /** For every {@code buyQty} units sold, {@code freeQty} units given free, reimbursed at a value per free unit. */
        BUY_X_GET_Y;

        public static Mechanic parse(String s) {
            return pick(Mechanic.class, s, "SLAB");
        }
    }

    /** What a slab threshold is measured in. */
    public enum Basis {
        UNITS, VALUE;

        public static Basis parse(String s) {
            return pick(Basis.class, s, "VALUE");
        }
    }

    /** What the slab or offer is evaluated over. */
    public enum Scope {
        /** Each sales invoice on its own (on-invoice trade discount passed to the retailer). */
        INVOICE("per invoice"),
        /** Each retailer's total over the scheme period (retailer QPS). */
        RETAILER("per retailer, over the period"),
        /** The distributor's total over the scheme period (distributor QPS / target scheme). */
        DISTRIBUTOR("distributor total, over the period");

        private final String label;

        Scope(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static Scope parse(String s) {
            return pick(Scope.class, s, "INVOICE");
        }
    }

    /** What a slab pays. */
    public enum Payout {
        /** {@code rate} basis points of the eligible value. */
        PERCENT,
        /** {@code rate} minor units for every eligible unit. */
        PER_UNIT,
        /** {@code rate} minor units, once. */
        FLAT;

        public static Payout parse(String s) {
            return pick(Payout.class, s, "PERCENT");
        }
    }

    /**
     * A slab: reaching {@code from} (units, or minor units of value) earns {@code payout} at {@code rate}.
     */
    public record Slab(long from, Payout payout, long rate) {
        public Slab {
            if (from <= 0) {
                throw new IllegalArgumentException("a slab must start above zero");
            }
            if (rate < 0 || (payout == Payout.PERCENT && rate > 10_000)) {
                throw new IllegalArgumentException("slab rate out of range");
            }
        }
    }

    /** A claim lodged with the company. */
    public record Lodgement(String claimNo, LocalDate date, long amount, String note) {
        public Lodgement {
            claimNo = clean(claimNo);
            note = clean(note);
            if (claimNo.isEmpty()) {
                throw new IllegalArgumentException("the claim number or reference is required");
            }
            if (date == null) {
                throw new IllegalArgumentException("the lodgement date is required");
            }
            if (amount <= 0) {
                throw new IllegalArgumentException("a claim must be for more than zero");
            }
        }
    }

    private final String id;
    private String company = "";
    private String circular = "";
    private String name = "";
    private LocalDate from;
    private LocalDate to;
    private LocalDate claimBy;
    private List<String> skus = List.of();
    private Mechanic mechanic = Mechanic.SLAB;
    private Basis basis = Basis.VALUE;
    private Scope scope = Scope.INVOICE;
    private List<Slab> slabs = List.of();
    private long buyQty;
    private long freeQty;
    private long freeUnitValue;
    private long cap;
    private String notes = "";
    private final List<Lodgement> lodgements = new ArrayList<>();
    private boolean closed;
    private String closeNote = "";

    public Scheme(String id) {
        this.id = id;
    }

    /** Terms as typed in from the circular. All validation happens here. */
    public record Terms(String company, String circular, String name, LocalDate from, LocalDate to,
                        LocalDate claimBy, List<String> skus, Mechanic mechanic, Basis basis, Scope scope,
                        List<Slab> slabs, long buyQty, long freeQty, long freeUnitValue, long cap, String notes) {
    }

    public void setTerms(Terms t) {
        String c = clean(t.company());
        String n = clean(t.name());
        if (c.isEmpty()) {
            throw new IllegalArgumentException("the company (principal) is required");
        }
        if (n.isEmpty()) {
            throw new IllegalArgumentException("the scheme name is required");
        }
        if (t.from() == null || t.to() == null) {
            throw new IllegalArgumentException("the scheme's valid-from and valid-to dates are required");
        }
        if (t.to().isBefore(t.from())) {
            throw new IllegalArgumentException("the scheme ends before it starts");
        }
        if (t.claimBy() != null && t.claimBy().isBefore(t.to())) {
            throw new IllegalArgumentException("the claim deadline is before the scheme ends");
        }
        List<String> sk = new ArrayList<>();
        for (String s : t.skus() == null ? List.<String>of() : t.skus()) {
            String v = clean(s).toUpperCase(Locale.ROOT);
            if (!v.isEmpty() && !sk.contains(v)) {
                if (v.indexOf('*') >= 0 && v.indexOf('*') != v.length() - 1) {
                    throw new IllegalArgumentException("a wildcard may only end a SKU pattern: " + v);
                }
                sk.add(v);
            }
        }
        if (sk.isEmpty()) {
            throw new IllegalArgumentException("list the SKUs the circular covers (a trailing * matches a prefix, e.g. CLG-*)");
        }
        if (t.cap() < 0) {
            throw new IllegalArgumentException("the cap cannot be negative");
        }
        List<Slab> sl = new ArrayList<>();
        if (t.mechanic() == Mechanic.SLAB) {
            sl.addAll(t.slabs() == null ? List.of() : t.slabs());
            sl.sort((a, b) -> Long.compare(a.from(), b.from()));
            if (sl.isEmpty()) {
                throw new IllegalArgumentException("a slab scheme needs at least one slab");
            }
            for (int i = 1; i < sl.size(); i++) {
                if (sl.get(i).from() == sl.get(i - 1).from()) {
                    throw new IllegalArgumentException("two slabs start at the same threshold");
                }
            }
        } else {
            if (t.buyQty() <= 0 || t.freeQty() <= 0) {
                throw new IllegalArgumentException("buy-X-get-Y needs X and Y above zero");
            }
            if (t.freeUnitValue() <= 0) {
                throw new IllegalArgumentException("enter the value the company reimburses per free unit");
            }
        }
        company = c;
        circular = clean(t.circular());
        name = n;
        from = t.from();
        to = t.to();
        claimBy = t.claimBy();
        skus = List.copyOf(sk);
        mechanic = t.mechanic();
        basis = t.mechanic() == Mechanic.SLAB ? t.basis() : Basis.UNITS;
        scope = t.scope();
        slabs = List.copyOf(sl);
        buyQty = t.mechanic() == Mechanic.SLAB ? 0 : t.buyQty();
        freeQty = t.mechanic() == Mechanic.SLAB ? 0 : t.freeQty();
        freeUnitValue = t.mechanic() == Mechanic.SLAB ? 0 : t.freeUnitValue();
        cap = t.cap();
        notes = clean(t.notes());
    }

    public Terms terms() {
        return new Terms(company, circular, name, from, to, claimBy, skus, mechanic, basis, scope, slabs,
                buyQty, freeQty, freeUnitValue, cap, notes);
    }

    /** Does this SKU fall under the scheme? Exact match, or a pattern ending in *. */
    public boolean covers(String sku) {
        String s = clean(sku).toUpperCase(Locale.ROOT);
        for (String p : skus) {
            if (p.endsWith("*") ? s.startsWith(p.substring(0, p.length() - 1)) : s.equals(p)) {
                return true;
            }
        }
        return false;
    }

    public boolean runs(LocalDate d) {
        return !d.isBefore(from) && !d.isAfter(to);
    }

    void lodge(Lodgement l) {
        for (Lodgement x : lodgements) {
            if (x.claimNo().equalsIgnoreCase(l.claimNo())) {
                throw new IllegalArgumentException("claim " + l.claimNo() + " is already recorded on this scheme");
            }
        }
        lodgements.add(l);
    }

    void removeLodgement(String claimNo) {
        if (!lodgements.removeIf(l -> l.claimNo().equalsIgnoreCase(clean(claimNo)))) {
            throw new IllegalArgumentException("no claim " + claimNo + " on this scheme");
        }
    }

    void close(String note) {
        closed = true;
        closeNote = clean(note);
    }

    void reopen() {
        closed = false;
        closeNote = "";
    }

    public long lodged() {
        long sum = 0;
        for (Lodgement l : lodgements) {
            sum = Math.addExact(sum, l.amount());
        }
        return sum;
    }

    public String id() {
        return id;
    }

    public String company() {
        return company;
    }

    public String circular() {
        return circular;
    }

    public String name() {
        return name;
    }

    public LocalDate from() {
        return from;
    }

    public LocalDate to() {
        return to;
    }

    public LocalDate claimBy() {
        return claimBy;
    }

    public List<String> skus() {
        return skus;
    }

    public Mechanic mechanic() {
        return mechanic;
    }

    public Basis basis() {
        return basis;
    }

    public Scope scope() {
        return scope;
    }

    public List<Slab> slabs() {
        return slabs;
    }

    public long buyQty() {
        return buyQty;
    }

    public long freeQty() {
        return freeQty;
    }

    public long freeUnitValue() {
        return freeUnitValue;
    }

    public long cap() {
        return cap;
    }

    public String notes() {
        return notes;
    }

    public List<Lodgement> lodgements() {
        return Collections.unmodifiableList(lodgements);
    }

    public boolean closed() {
        return closed;
    }

    public String closeNote() {
        return closeNote;
    }

    static String clean(String s) {
        return s == null ? "" : s.trim();
    }

    private static <E extends Enum<E>> E pick(Class<E> type, String s, String fallback) {
        String v = clean(s).toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        try {
            return Enum.valueOf(type, v.isEmpty() ? fallback : v);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown " + type.getSimpleName().toLowerCase(Locale.ROOT) + " \"" + s + "\"");
        }
    }
}
