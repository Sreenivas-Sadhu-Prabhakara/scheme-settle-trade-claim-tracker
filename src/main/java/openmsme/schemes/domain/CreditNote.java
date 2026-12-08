package openmsme.schemes.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A credit note the company issued to the distributor, and how its value is
 * spread across schemes. Companies often settle several schemes in one note,
 * so a note carries a list of allocations; whatever is not allocated is shown
 * as unexplained money until it is.
 *
 * @param taxable the value the note credits before tax — this is what settles claims
 * @param tax     GST/VAT on the note, if it is a tax credit note; 0 for a financial (commercial) note
 */
public record CreditNote(String id, String company, String number, LocalDate date, Kind kind, long taxable,
                         long tax, List<Allocation> allocations, String note) {

    public enum Kind {
        /** Issued with tax, reducing the original supply's taxable value (GST: s.34 CGST Act). */
        TAX,
        /** A commercial / financial credit without tax. */
        FINANCIAL;

        public static Kind parse(String s) {
            String v = Scheme.clean(s).toUpperCase(Locale.ROOT);
            if (v.isEmpty() || v.equals("FINANCIAL")) {
                return FINANCIAL;
            }
            if (v.equals("TAX")) {
                return TAX;
            }
            throw new IllegalArgumentException("unknown credit note kind \"" + s + "\" (TAX or FINANCIAL)");
        }
    }

    public record Allocation(String schemeId, long amount) {
        public Allocation {
            schemeId = Scheme.clean(schemeId);
            if (schemeId.isEmpty()) {
                throw new IllegalArgumentException("choose the scheme each amount settles");
            }
            if (amount <= 0) {
                throw new IllegalArgumentException("an allocation must be above zero");
            }
        }
    }

    public CreditNote {
        company = Scheme.clean(company);
        number = Scheme.clean(number);
        note = Scheme.clean(note);
        if (company.isEmpty()) {
            throw new IllegalArgumentException("the company that issued the credit note is required");
        }
        if (number.isEmpty()) {
            throw new IllegalArgumentException("the credit note number is required");
        }
        if (date == null) {
            throw new IllegalArgumentException("the credit note date is required");
        }
        if (taxable <= 0) {
            throw new IllegalArgumentException("the credit note's value before tax must be above zero");
        }
        if (tax < 0) {
            throw new IllegalArgumentException("tax cannot be negative");
        }
        if (kind == Kind.FINANCIAL && tax != 0) {
            throw new IllegalArgumentException("a financial credit note carries no tax; choose TAX if GST/VAT is charged on it");
        }
        List<Allocation> al = new ArrayList<>(allocations == null ? List.of() : allocations);
        long sum = 0;
        List<String> seen = new ArrayList<>();
        for (Allocation a : al) {
            if (seen.contains(a.schemeId())) {
                throw new IllegalArgumentException("scheme " + a.schemeId() + " is allocated twice on one credit note");
            }
            seen.add(a.schemeId());
            sum = Math.addExact(sum, a.amount());
        }
        if (sum > taxable) {
            throw new IllegalArgumentException("allocations add up to more than the credit note's value before tax");
        }
        allocations = List.copyOf(al);
    }

    public long allocated() {
        long sum = 0;
        for (Allocation a : allocations) {
            sum += a.amount();
        }
        return sum;
    }

    public long unallocated() {
        return taxable - allocated();
    }

    public long allocatedTo(String schemeId) {
        for (Allocation a : allocations) {
            if (a.schemeId().equals(schemeId)) {
                return a.amount();
            }
        }
        return 0;
    }
}
