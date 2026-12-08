package openmsme.schemes.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything the distributor keeps: schemes, posted sales, the company's
 * credit notes and the settings. Every change goes through here so the rules
 * are enforced in one place.
 */
public final class Book {

    private final List<Scheme> schemes = new ArrayList<>();
    private final List<Sale> sales = new ArrayList<>();
    private final List<CreditNote> notes = new ArrayList<>();
    private Settings settings = Settings.DEFAULT;
    private int nextScheme = 1;
    private int nextNote = 1;

    // ---------- schemes ----------

    public List<Scheme> schemes() {
        return Collections.unmodifiableList(schemes);
    }

    public Scheme scheme(String id) {
        for (Scheme s : schemes) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        throw new IllegalArgumentException("no scheme " + id);
    }

    public Scheme addScheme(Scheme.Terms t) {
        Scheme s = new Scheme("S" + nextScheme);
        s.setTerms(t);
        requireUniqueCircular(s, null);
        nextScheme++;
        schemes.add(s);
        return s;
    }

    /** Changing terms is allowed after lodging — circulars get amended — and the accrual simply recomputes. */
    public Scheme updateScheme(String id, Scheme.Terms t) {
        Scheme s = scheme(id);
        Scheme probe = new Scheme(id);
        probe.setTerms(t);
        requireUniqueCircular(probe, id);
        if (!probe.company().equalsIgnoreCase(s.company()) && settledAmount(id) > 0) {
            throw new IllegalStateException("credit notes from " + s.company() + " are allocated to this scheme; "
                    + "remove them before changing the company");
        }
        s.setTerms(t);
        return s;
    }

    public void deleteScheme(String id) {
        Scheme s = scheme(id);
        if (!s.lodgements().isEmpty() || settledAmount(id) > 0) {
            throw new IllegalStateException("scheme " + id + " has claims or credit notes against it; close it instead");
        }
        schemes.remove(s);
    }

    private void requireUniqueCircular(Scheme s, String self) {
        if (s.circular().isEmpty()) {
            return;
        }
        for (Scheme x : schemes) {
            if (!x.id().equals(self) && x.company().equalsIgnoreCase(s.company())
                    && x.circular().equalsIgnoreCase(s.circular())) {
                throw new IllegalArgumentException("circular " + s.circular() + " from " + s.company()
                        + " is already scheme " + x.id());
            }
        }
    }

    /**
     * Records a claim lodged with the company. The default amount is everything
     * earned and not yet claimed; a claim for more than the sales support is refused.
     */
    public Scheme.Lodgement lodge(String id, String claimNo, LocalDate date, Long amount, String note, LocalDate today) {
        Scheme s = scheme(id);
        if (s.closed()) {
            throw new IllegalStateException("scheme " + id + " is closed; reopen it first");
        }
        if (date != null && date.isAfter(today)) {
            throw new IllegalArgumentException("the lodgement date is in the future");
        }
        if (date != null && date.isBefore(s.from())) {
            throw new IllegalArgumentException("the lodgement date is before the scheme started");
        }
        long accrued = Accrual.compute(s, sales).total();
        long open = accrued - s.lodged();
        long amt = amount == null ? open : amount;
        if (amt > open) {
            throw new IllegalArgumentException("the sales support " + Money.show(Math.max(0, open), settings.currency())
                    + " more than already lodged; a claim for " + Money.show(amt, settings.currency()) + " would over-claim");
        }
        Scheme.Lodgement l = new Scheme.Lodgement(claimNo, date, amt, note);
        s.lodge(l);
        return l;
    }

    public void removeLodgement(String id, String claimNo) {
        scheme(id).removeLodgement(claimNo);
    }

    public void close(String id, String note) {
        Scheme s = scheme(id);
        if (Scheme.clean(note).isEmpty()) {
            throw new IllegalArgumentException("say why the scheme is being closed (e.g. short-settlement accepted)");
        }
        s.close(note);
    }

    public void reopen(String id) {
        scheme(id).reopen();
    }

    // ---------- sales ----------

    public List<Sale> sales() {
        return Collections.unmodifiableList(sales);
    }

    private Sale findSale(String invoiceNo) {
        for (Sale s : sales) {
            if (s.invoiceNo().equalsIgnoreCase(invoiceNo)) {
                return s;
            }
        }
        return null;
    }

    /**
     * Posts a sale or a return. Invoice numbers are unique. A return must name a
     * posted sale, be dated on or after it, and not return more of any SKU than
     * that sale still has unreturned.
     */
    public Sale postSale(Sale sale) {
        if (findSale(sale.invoiceNo()) != null) {
            throw new IllegalArgumentException("invoice " + sale.invoiceNo() + " is already posted");
        }
        if (sale.isReturn()) {
            Sale orig = findSale(sale.returnOf());
            if (orig == null || orig.isReturn()) {
                throw new IllegalArgumentException("return " + sale.invoiceNo() + ": no sale " + sale.returnOf() + " is posted");
            }
            if (sale.date().isBefore(orig.date())) {
                throw new IllegalArgumentException("return " + sale.invoiceNo() + " is dated before the sale it reverses");
            }
            Map<String, Long> left = new HashMap<>();
            for (Sale.Line l : orig.lines()) {
                left.merge(l.sku(), l.qty(), Long::sum);
            }
            for (Sale r : sales) {
                if (r.isReturn() && r.returnOf().equalsIgnoreCase(orig.invoiceNo())) {
                    for (Sale.Line l : r.lines()) {
                        left.merge(l.sku(), -l.qty(), Long::sum);
                    }
                }
            }
            for (Sale.Line l : sale.lines()) {
                left.merge(l.sku(), -l.qty(), Long::sum);
            }
            for (Map.Entry<String, Long> e : left.entrySet()) {
                if (e.getValue() < 0) {
                    throw new IllegalArgumentException("return " + sale.invoiceNo() + " returns more " + e.getKey()
                            + " than invoice " + orig.invoiceNo() + " still has unreturned");
                }
            }
            sale = new Sale(sale.invoiceNo(), sale.date(), orig.retailer(), orig.invoiceNo(), sale.lines());
        }
        sales.add(sale);
        return sale;
    }

    /** Posts many invoices at once: all or nothing. */
    public int postAll(List<Sale> batch) {
        int before = sales.size();
        try {
            for (Sale s : batch) {
                postSale(s);
            }
        } catch (RuntimeException e) {
            while (sales.size() > before) {
                sales.remove(sales.size() - 1);
            }
            throw e;
        }
        return batch.size();
    }

    public void deleteSale(String invoiceNo) {
        Sale s = findSale(invoiceNo);
        if (s == null) {
            throw new IllegalArgumentException("no invoice " + invoiceNo);
        }
        for (Sale r : sales) {
            if (r.isReturn() && r.returnOf().equalsIgnoreCase(s.invoiceNo())) {
                throw new IllegalStateException("invoice " + s.invoiceNo() + " has return " + r.invoiceNo()
                        + " against it; delete the return first");
            }
        }
        sales.remove(s);
    }

    // ---------- credit notes ----------

    public List<CreditNote> notes() {
        return Collections.unmodifiableList(notes);
    }

    /** Records a credit note. Each allocation must go to a scheme of the same company. */
    public CreditNote addNote(String company, String number, LocalDate date, CreditNote.Kind kind, long taxable,
                              long tax, List<CreditNote.Allocation> allocations, String note) {
        CreditNote n = new CreditNote("C" + nextNote, company, number, date, kind, taxable, tax, allocations, note);
        check(n, null);
        nextNote++;
        notes.add(n);
        return n;
    }

    /** Replaces a credit note's details, typically to change how it is allocated. */
    public CreditNote updateNote(String id, String company, String number, LocalDate date, CreditNote.Kind kind,
                                 long taxable, long tax, List<CreditNote.Allocation> allocations, String note) {
        CreditNote old = note(id);
        CreditNote n = new CreditNote(id, company, number, date, kind, taxable, tax, allocations, note);
        check(n, id);
        notes.set(notes.indexOf(old), n);
        return n;
    }

    public void deleteNote(String id) {
        notes.remove(note(id));
    }

    public CreditNote note(String id) {
        for (CreditNote n : notes) {
            if (n.id().equals(id)) {
                return n;
            }
        }
        throw new IllegalArgumentException("no credit note " + id);
    }

    private void check(CreditNote n, String self) {
        for (CreditNote x : notes) {
            if (!x.id().equals(self) && x.company().equalsIgnoreCase(n.company())
                    && x.number().equalsIgnoreCase(n.number())) {
                throw new IllegalArgumentException("credit note " + n.number() + " from " + n.company() + " is already recorded");
            }
        }
        for (CreditNote.Allocation a : n.allocations()) {
            Scheme s = scheme(a.schemeId());
            if (!s.company().equalsIgnoreCase(n.company())) {
                throw new IllegalArgumentException("scheme " + s.id() + " is " + s.company() + "'s, not " + n.company() + "'s");
            }
        }
    }

    long settledAmount(String schemeId) {
        long sum = 0;
        for (CreditNote n : notes) {
            sum += n.allocatedTo(schemeId);
        }
        return sum;
    }

    // ---------- views ----------

    public Reconciliation.View view(String id, LocalDate today) {
        return Reconciliation.of(scheme(id), sales, notes, today, settings);
    }

    public List<Reconciliation.View> views(LocalDate today) {
        List<Reconciliation.View> out = new ArrayList<>();
        for (Scheme s : schemes) {
            out.add(Reconciliation.of(s, sales, notes, today, settings));
        }
        return out;
    }

    public Settings settings() {
        return settings;
    }

    public void setSettings(Settings s) {
        settings = s;
    }

    public int nextScheme() {
        return nextScheme;
    }

    public int nextNote() {
        return nextNote;
    }

    /** Puts a saved book back exactly as it was, without re-running the posting rules on history. */
    public void restore(List<Scheme> s, List<Sale> sl, List<CreditNote> n, Settings cfg, int ns, int nn) {
        schemes.clear();
        schemes.addAll(s);
        sales.clear();
        sales.addAll(sl);
        notes.clear();
        notes.addAll(n);
        settings = cfg;
        nextScheme = ns;
        nextNote = nn;
    }

    /** For restoring a saved scheme's claims and closed state. */
    public static void restoreClaims(Scheme s, List<Scheme.Lodgement> lodgements, boolean closed, String closeNote) {
        for (Scheme.Lodgement l : lodgements) {
            s.lodge(l);
        }
        if (closed) {
            s.close(closeNote);
        }
    }
}
