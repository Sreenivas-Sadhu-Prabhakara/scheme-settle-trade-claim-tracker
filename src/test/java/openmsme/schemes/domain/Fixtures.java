package openmsme.schemes.domain;

import java.time.LocalDate;
import java.util.List;

final class Fixtures {

    private Fixtures() {
    }

    static final LocalDate FROM = LocalDate.of(2026, 10, 1);
    static final LocalDate TO = LocalDate.of(2026, 10, 31);
    static final LocalDate CLAIM_BY = LocalDate.of(2026, 11, 30);

    /** Value slabs per invoice: from 10,000 earn 2%, from 25,000 earn 3%. */
    static Scheme.Terms valueSlabs(Scheme.Scope scope) {
        return new Scheme.Terms("Colgate", "CIR/2026/101", "Oct retailer push", FROM, TO, CLAIM_BY,
                List.of("CLG-*"), Scheme.Mechanic.SLAB, Scheme.Basis.VALUE, scope,
                List.of(new Scheme.Slab(1_000_000, Scheme.Payout.PERCENT, 200),
                        new Scheme.Slab(2_500_000, Scheme.Payout.PERCENT, 300)),
                0, 0, 0, 0, "");
    }

    /** Buy 10 get 1 on soap, reimbursed at 32.50 per free unit, per invoice. */
    static Scheme.Terms buy10get1() {
        return new Scheme.Terms("Colgate", "CIR/2026/102", "Soap 10+1", FROM, TO, CLAIM_BY,
                List.of("CLG-SOAP-100G"), Scheme.Mechanic.BUY_X_GET_Y, Scheme.Basis.UNITS, Scheme.Scope.INVOICE,
                List.of(), 10, 1, 3_250, 0, "");
    }

    static Scheme scheme(String id, Scheme.Terms t) {
        Scheme s = new Scheme(id);
        s.setTerms(t);
        return s;
    }

    static Sale sale(String no, LocalDate d, String retailer, Sale.Line... lines) {
        return new Sale(no, d, retailer, "", List.of(lines));
    }

    static Sale ret(String no, LocalDate d, String of, Sale.Line... lines) {
        return new Sale(no, d, "", of, List.of(lines));
    }

    static Sale.Line line(String sku, long qty, long value) {
        return new Sale.Line(sku, qty, value);
    }

    static LocalDate oct(int day) {
        return LocalDate.of(2026, 10, day);
    }
}
