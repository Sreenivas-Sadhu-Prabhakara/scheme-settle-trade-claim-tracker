package openmsme.schemes.domain;

import static openmsme.schemes.domain.Fixtures.line;
import static openmsme.schemes.domain.Fixtures.oct;
import static openmsme.schemes.domain.Fixtures.ret;
import static openmsme.schemes.domain.Fixtures.sale;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReconciliationTest {

    private Book book;

    @BeforeEach
    void setUp() {
        book = new Book();
        book.addScheme(Fixtures.valueSlabs(Scheme.Scope.INVOICE));
        book.postSale(sale("A1", oct(3), "Sri Ganesh Stores", line("CLG-PASTE-100G", 120, 1_200_000)));
        book.postSale(sale("A2", oct(10), "Sri Ganesh Stores", line("CLG-PASTE-100G", 300, 3_000_000)));
        // accrued: 2% of 12,000 + 3% of 30,000 = 240 + 900 = ₹1,140
    }

    private Reconciliation.View at(LocalDate d) {
        return book.view("S1", d);
    }

    private static boolean says(Reconciliation.View v, Reconciliation.Finding.Level level, String text) {
        return v.findings().stream().anyMatch(f -> f.level() == level && f.message().contains(text));
    }

    @Test
    void runningSchemeHasNothingToSay() {
        Reconciliation.View v = at(oct(15));
        assertEquals(Reconciliation.Status.ACCRUING, v.status());
        assertEquals(114_000, v.accrual().total());
        assertEquals(114_000, v.unlodged());
        assertTrue(v.findings().isEmpty());
    }

    @Test
    void endedSchemeIsToLodgeThenWarnsThenLapses() {
        Reconciliation.View nov5 = at(LocalDate.of(2026, 11, 5));
        assertEquals(Reconciliation.Status.TO_LODGE, nov5.status());
        assertTrue(says(nov5, Reconciliation.Finding.Level.WARN, "ready to lodge"));
        assertTrue(says(at(LocalDate.of(2026, 11, 20)), Reconciliation.Finding.Level.WARN, "claim deadline is 2026-11-30 (10 days)"));
        Reconciliation.View dec = at(LocalDate.of(2026, 12, 5));
        assertTrue(says(dec, Reconciliation.Finding.Level.BAD, "claim window closed on 2026-11-30 with ₹1,140.00"));
    }

    @Test
    void lodgeAwaitAgeShortSettleAndClose() {
        LocalDate nov5 = LocalDate.of(2026, 11, 5);
        assertThrows(IllegalArgumentException.class,
                () -> book.lodge("S1", "CLM-1", nov5, 114_001L, "", nov5));
        Scheme.Lodgement l = book.lodge("S1", "CLM-1", nov5, null, "via DMS", nov5);
        assertEquals(114_000, l.amount());
        assertThrows(IllegalArgumentException.class, () -> book.lodge("S1", "CLM-2", nov5, null, "", nov5));

        Reconciliation.View v = at(nov5.plusDays(10));
        assertEquals(Reconciliation.Status.AWAITING, v.status());
        assertTrue(v.findings().isEmpty());
        assertTrue(says(at(nov5.plusDays(61)), Reconciliation.Finding.Level.WARN, "61 days ago"));

        book.addNote("colgate", "CN-778", LocalDate.of(2026, 12, 1), CreditNote.Kind.FINANCIAL, 100_000, 0,
                List.of(new CreditNote.Allocation("S1", 100_000)), "");
        v = at(LocalDate.of(2026, 12, 2));
        assertEquals(Reconciliation.Status.SHORT, v.status());
        assertEquals(14_000, v.shortfall());
        assertTrue(says(v, Reconciliation.Finding.Level.BAD, "Short-settled by ₹140.00"));

        book.setSettings(new Settings("INR", 14_000, 15, 60));
        assertEquals(Reconciliation.Status.SETTLED, at(LocalDate.of(2026, 12, 2)).status());
        book.setSettings(Settings.DEFAULT);

        assertThrows(IllegalArgumentException.class, () -> book.close("S1", " "));
        book.close("S1", "short-settlement accepted by ASM");
        v = at(LocalDate.of(2026, 12, 2));
        assertEquals(Reconciliation.Status.CLOSED, v.status());
        assertTrue(v.findings().isEmpty());
        assertEquals(0, Reconciliation.Totals.of(List.of(v)).shortfall());
        assertThrows(IllegalStateException.class, () -> book.lodge("S1", "CLM-9", nov5, null, "", nov5));
        book.reopen("S1");
        assertEquals(Reconciliation.Status.SHORT, at(LocalDate.of(2026, 12, 2)).status());
    }

    @Test
    void salesAfterLodgingAskForASupplementaryClaim() {
        LocalDate nov5 = LocalDate.of(2026, 11, 5);
        book.lodge("S1", "CLM-1", nov5, null, "", nov5);
        book.postSale(sale("A3", oct(30), "Lakshmi Traders", line("CLG-PASTE-100G", 100, 1_000_000)));
        Reconciliation.View v = at(LocalDate.of(2026, 11, 6));
        assertEquals(20_000, v.unlodged());
        assertTrue(says(v, Reconciliation.Finding.Level.WARN, "Lodge a supplementary claim"));
        book.lodge("S1", "CLM-1A", LocalDate.of(2026, 11, 6), null, "supplementary", LocalDate.of(2026, 11, 6));
        assertEquals(134_000, at(LocalDate.of(2026, 11, 6)).lodged());
    }

    @Test
    void returnsAfterLodgingShowAnOverClaim() {
        LocalDate nov5 = LocalDate.of(2026, 11, 5);
        book.lodge("S1", "CLM-1", nov5, null, "", nov5);
        book.postSale(ret("R1", LocalDate.of(2026, 11, 8), "A2", line("CLG-PASTE-100G", 100, 1_000_000)));
        Reconciliation.View v = at(LocalDate.of(2026, 11, 9));
        assertEquals(64_000, v.accrual().total()); // 240 + 2% of 20,000
        assertTrue(says(v, Reconciliation.Finding.Level.BAD, "deduct ₹500.00"));
    }

    @Test
    void overSettlementIsFlagged() {
        LocalDate nov5 = LocalDate.of(2026, 11, 5);
        book.lodge("S1", "CLM-1", nov5, 100_000L, "", nov5);
        book.addNote("Colgate", "CN-1", nov5, CreditNote.Kind.TAX, 120_000, 21_600,
                List.of(new CreditNote.Allocation("S1", 110_000)), "");
        Reconciliation.View v = at(nov5);
        assertEquals(Reconciliation.Status.OVER, v.status());
        assertTrue(says(v, Reconciliation.Finding.Level.WARN, "₹100.00 more than was claimed"));
        assertEquals(10_000, book.note("C1").unallocated());
    }
}
