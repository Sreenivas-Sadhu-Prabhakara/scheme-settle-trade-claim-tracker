package openmsme.schemes.domain;

import static openmsme.schemes.domain.Fixtures.line;
import static openmsme.schemes.domain.Fixtures.oct;
import static openmsme.schemes.domain.Fixtures.ret;
import static openmsme.schemes.domain.Fixtures.sale;
import static openmsme.schemes.domain.Fixtures.scheme;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class AccrualTest {

    private final List<Sale> sales = List.of(
            sale("A1", oct(3), "Sri Ganesh Stores", line("CLG-PASTE-100G", 100, 1_000_000), line("CLG-SOAP-100G", 10, 200_000),
                    line("HUL-SOAP", 50, 900_000)),
            sale("A2", oct(10), "Sri Ganesh Stores", line("CLG-PASTE-100G", 300, 3_000_000)),
            sale("A3", oct(12), "Lakshmi Traders", line("CLG-PASTE-100G", 80, 800_000)),
            sale("A0", LocalDate.of(2026, 9, 30), "Lakshmi Traders", line("CLG-PASTE-100G", 900, 9_000_000)),
            sale("A4", oct(20), "Lakshmi Traders", line("HUL-SOAP", 500, 9_000_000)));

    @Test
    void invoiceSlabsApplyToEachInvoiceOnItsOwn() {
        Accrual.Result r = Accrual.compute(scheme("S1", Fixtures.valueSlabs(Scheme.Scope.INVOICE)), sales);
        // A0 is before the scheme; A4 has no covered SKU.
        assertEquals(3, r.lines().size());
        Accrual.Line a1 = r.lines().get(0);
        assertEquals("A1", a1.key());
        assertEquals(1_200_000, a1.value());  // HUL soap is not covered
        assertEquals(0, a1.slab());
        assertEquals(24_000, a1.amount());    // 2% of 12,000
        assertEquals(1_300_000, a1.toNext());
        Accrual.Line a2 = r.lines().get(1);
        assertEquals(1, a2.slab());
        assertEquals(90_000, a2.amount());    // 3% of 30,000: the whole value, not just the part above the slab
        assertEquals(0, a2.toNext());
        Accrual.Line a3 = r.lines().get(2);
        assertEquals(-1, a3.slab());
        assertEquals(0, a3.amount());
        assertEquals(200_000, a3.toNext());
        assertEquals(114_000, r.total());
        assertEquals(2, r.earning());
    }

    @Test
    void aReturnAfterTheSchemeEndedStillReducesTheInvoiceItReverses() {
        List<Sale> withReturn = new java.util.ArrayList<>(sales);
        withReturn.add(ret("R1", LocalDate.of(2026, 11, 5), "A2", line("CLG-PASTE-100G", 60, 600_000)));
        Accrual.Result r = Accrual.compute(scheme("S1", Fixtures.valueSlabs(Scheme.Scope.INVOICE)), withReturn);
        Accrual.Line a2 = r.lines().get(1);
        assertEquals(240, a2.units());
        assertEquals(2_400_000, a2.value());
        assertEquals(0, a2.slab());          // dropped to the 2% slab
        assertEquals(48_000, a2.amount());
    }

    @Test
    void retailerScopeTotalsEachRetailerOverThePeriod() {
        Accrual.Result r = Accrual.compute(scheme("S1", Fixtures.valueSlabs(Scheme.Scope.RETAILER)), sales);
        assertEquals(2, r.lines().size());
        Accrual.Line lak = r.lines().get(0);
        assertEquals("Lakshmi Traders", lak.label());
        assertEquals(800_000, lak.value());
        assertEquals(0, lak.amount());
        Accrual.Line sri = r.lines().get(1);
        assertEquals(4_200_000, sri.value());
        assertEquals(126_000, sri.amount()); // 3% of 42,000
    }

    @Test
    void distributorScopeTotalsEverything() {
        Accrual.Result r = Accrual.compute(scheme("S1", Fixtures.valueSlabs(Scheme.Scope.DISTRIBUTOR)), sales);
        assertEquals(1, r.lines().size());
        assertEquals(5_000_000, r.lines().get(0).value());
        assertEquals(150_000, r.total());
    }

    @Test
    void buyXGetYCountsWholeSetsOnly() {
        Scheme s = scheme("S2", Fixtures.buy10get1());
        List<Sale> soap = List.of(sale("B1", oct(5), "X", line("CLG-SOAP-100G", 25, 500_000)),
                sale("B2", oct(6), "Y", line("CLG-SOAP-100G", 9, 180_000)));
        Accrual.Result r = Accrual.compute(s, soap);
        assertEquals(2, r.lines().get(0).free());
        assertEquals(6_500, r.lines().get(0).amount());
        assertEquals(5, r.lines().get(0).toNext());
        assertEquals(0, r.lines().get(1).free());
        assertEquals(1, r.lines().get(1).toNext());
        assertEquals(6_500, r.total());
    }

    @Test
    void unitSlabsPayPerUnitOrFlat() {
        Scheme.Terms t = new Scheme.Terms("Dabur", "", "QPS", Fixtures.FROM, Fixtures.TO, null, List.of("DB-*"),
                Scheme.Mechanic.SLAB, Scheme.Basis.UNITS, Scheme.Scope.RETAILER,
                List.of(new Scheme.Slab(100, Scheme.Payout.PER_UNIT, 150), new Scheme.Slab(500, Scheme.Payout.FLAT, 100_000)),
                0, 0, 0, 0, "");
        Scheme s = scheme("S3", t);
        Accrual.Line small = Accrual.evaluate(s, "k", "k", null, 120, 0);
        assertEquals(18_000, small.amount());  // 120 × 1.50
        assertEquals(380, small.toNext());
        Accrual.Line big = Accrual.evaluate(s, "k", "k", null, 600, 0);
        assertEquals(100_000, big.amount());
        assertEquals(0, Accrual.evaluate(s, "k", "k", null, 99, 0).amount());
    }

    @Test
    void theCapLimitsTheClaim() {
        Scheme.Terms t = Fixtures.valueSlabs(Scheme.Scope.DISTRIBUTOR);
        Scheme.Terms capped = new Scheme.Terms(t.company(), t.circular(), t.name(), t.from(), t.to(), t.claimBy(),
                t.skus(), t.mechanic(), t.basis(), t.scope(), t.slabs(), 0, 0, 0, 100_000, "");
        Accrual.Result r = Accrual.compute(scheme("S1", capped), sales);
        assertTrue(r.capped());
        assertEquals(150_000, r.gross());
        assertEquals(100_000, r.total());
        assertFalse(Accrual.compute(scheme("S1", t), sales).capped());
    }

    @Test
    void wildcardsMatchPrefixesOnly() {
        Scheme s = scheme("S1", Fixtures.valueSlabs(Scheme.Scope.INVOICE));
        assertTrue(s.covers("clg-paste-100g"));
        assertFalse(s.covers("XCLG-PASTE"));
        Scheme exact = scheme("S2", Fixtures.buy10get1());
        assertTrue(exact.covers("CLG-SOAP-100G"));
        assertFalse(exact.covers("CLG-SOAP-100G-PACK"));
    }
}
