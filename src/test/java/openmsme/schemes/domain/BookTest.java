package openmsme.schemes.domain;

import static openmsme.schemes.domain.Fixtures.line;
import static openmsme.schemes.domain.Fixtures.oct;
import static openmsme.schemes.domain.Fixtures.ret;
import static openmsme.schemes.domain.Fixtures.sale;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BookTest {

    private Book book;

    @BeforeEach
    void setUp() {
        book = new Book();
        book.addScheme(Fixtures.valueSlabs(Scheme.Scope.INVOICE));
        book.postSale(sale("A1", oct(3), "Sri Ganesh Stores", line("CLG-PASTE-100G", 120, 1_200_000)));
    }

    @Test
    void invoiceNumbersAndCircularsAreUnique() {
        assertThrows(IllegalArgumentException.class,
                () -> book.postSale(sale("a1", oct(4), "X", line("CLG-A", 1, 100))));
        assertThrows(IllegalArgumentException.class, () -> book.addScheme(Fixtures.valueSlabs(Scheme.Scope.RETAILER)));
        assertEquals("S2", book.addScheme(Fixtures.buy10get1()).id());
    }

    @Test
    void returnsMustMatchAPostedSale() {
        assertThrows(IllegalArgumentException.class, () -> book.postSale(ret("R1", oct(5), "NOPE", line("CLG-PASTE-100G", 1, 100))));
        assertThrows(IllegalArgumentException.class, () -> book.postSale(ret("R1", oct(2), "A1", line("CLG-PASTE-100G", 1, 100))));
        assertThrows(IllegalArgumentException.class, () -> book.postSale(ret("R1", oct(5), "A1", line("CLG-PASTE-100G", 121, 100))));
        assertThrows(IllegalArgumentException.class, () -> book.postSale(ret("R1", oct(5), "A1", line("CLG-OTHER", 1, 100))));
        Sale r = book.postSale(ret("R1", oct(5), "A1", line("CLG-PASTE-100G", 100, 1_000_000)));
        assertEquals("Sri Ganesh Stores", r.retailer());
        assertThrows(IllegalArgumentException.class, () -> book.postSale(ret("R2", oct(6), "A1", line("CLG-PASTE-100G", 21, 1))));
        book.postSale(ret("R2", oct(6), "A1", line("CLG-PASTE-100G", 20, 200_000)));
        assertThrows(IllegalStateException.class, () -> book.deleteSale("A1"));
        book.deleteSale("R2");
        book.deleteSale("R1");
        book.deleteSale("A1");
        assertEquals(0, book.sales().size());
    }

    @Test
    void aBatchIsAllOrNothing() {
        List<Sale> batch = List.of(sale("B1", oct(5), "X", line("CLG-A", 1, 100)),
                sale("A1", oct(5), "X", line("CLG-A", 1, 100)));
        assertThrows(IllegalArgumentException.class, () -> book.postAll(batch));
        assertEquals(1, book.sales().size());
    }

    @Test
    void creditNotesAreCheckedAgainstTheirCompanyAndValue() {
        book.addScheme(new Scheme.Terms("Dabur", "", "Honey QPS", Fixtures.FROM, Fixtures.TO, null, List.of("DB-*"),
                Scheme.Mechanic.SLAB, Scheme.Basis.UNITS, Scheme.Scope.DISTRIBUTOR,
                List.of(new Scheme.Slab(10, Scheme.Payout.FLAT, 50_000)), 0, 0, 0, 0, ""));
        LocalDate d = LocalDate.of(2026, 11, 20);
        assertThrows(IllegalArgumentException.class, () -> book.addNote("Colgate", "CN-1", d, CreditNote.Kind.FINANCIAL,
                10_000, 0, List.of(new CreditNote.Allocation("S2", 10_000)), ""));
        assertThrows(IllegalArgumentException.class, () -> book.addNote("Colgate", "CN-1", d, CreditNote.Kind.FINANCIAL,
                10_000, 0, List.of(new CreditNote.Allocation("S1", 10_001)), ""));
        assertThrows(IllegalArgumentException.class, () -> book.addNote("Colgate", "CN-1", d, CreditNote.Kind.FINANCIAL,
                10_000, 1_800, List.of(), ""));
        assertThrows(IllegalArgumentException.class, () -> book.addNote("Colgate", "CN-1", d, CreditNote.Kind.FINANCIAL,
                10_000, 0, List.of(new CreditNote.Allocation("S1", 1), new CreditNote.Allocation("S1", 1)), ""));
        CreditNote n = book.addNote("Colgate", "CN-1", d, CreditNote.Kind.TAX, 10_000, 1_800, List.of(), "");
        assertEquals(10_000, n.unallocated());
        assertThrows(IllegalArgumentException.class, () -> book.addNote("COLGATE", "cn-1", d, CreditNote.Kind.FINANCIAL,
                1, 0, List.of(), ""));
        book.updateNote(n.id(), "Colgate", "CN-1", d, CreditNote.Kind.TAX, 10_000, 1_800,
                List.of(new CreditNote.Allocation("S1", 6_000)), "");
        assertEquals(4_000, book.note(n.id()).unallocated());
    }

    @Test
    void aSchemeWithClaimsCannotBeDeletedOrMovedToAnotherCompany() {
        LocalDate d = LocalDate.of(2026, 11, 2);
        book.lodge("S1", "C-1", d, null, "", d);
        assertThrows(IllegalStateException.class, () -> book.deleteScheme("S1"));
        book.addNote("Colgate", "CN-1", d, CreditNote.Kind.FINANCIAL, 1_000, 0,
                List.of(new CreditNote.Allocation("S1", 1_000)), "");
        Scheme.Terms t = Fixtures.valueSlabs(Scheme.Scope.INVOICE);
        Scheme.Terms other = new Scheme.Terms("Nestle", t.circular(), t.name(), t.from(), t.to(), t.claimBy(), t.skus(),
                t.mechanic(), t.basis(), t.scope(), t.slabs(), 0, 0, 0, 0, "");
        assertThrows(IllegalStateException.class, () -> book.updateScheme("S1", other));
        book.removeLodgement("S1", "C-1");
        book.deleteNote("C1");
        book.deleteScheme("S1");
        assertEquals(0, book.schemes().size());
    }

    @Test
    void lodgingIsRefusedInTheFutureOrBeforeTheScheme() {
        LocalDate today = LocalDate.of(2026, 11, 2);
        assertThrows(IllegalArgumentException.class, () -> book.lodge("S1", "C-1", today.plusDays(1), null, "", today));
        assertThrows(IllegalArgumentException.class, () -> book.lodge("S1", "C-1", LocalDate.of(2026, 9, 1), null, "", today));
        assertThrows(IllegalArgumentException.class, () -> book.lodge("S1", "", today, null, "", today));
    }
}
