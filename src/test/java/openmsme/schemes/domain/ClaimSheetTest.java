package openmsme.schemes.domain;

import static openmsme.schemes.domain.Fixtures.line;
import static openmsme.schemes.domain.Fixtures.oct;
import static openmsme.schemes.domain.Fixtures.sale;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class ClaimSheetTest {

    @Test
    void claimStatementListsEarningInvoicesAndEscapesText() {
        Book b = new Book();
        b.addScheme(Fixtures.valueSlabs(Scheme.Scope.INVOICE));
        b.postSale(sale("A1", oct(3), "<b>Shop</b>", line("CLG-A", 120, 1_200_000)));
        b.postSale(sale("A2", oct(4), "Tiny", line("CLG-A", 1, 100)));
        LocalDate d = LocalDate.of(2026, 11, 2);
        Reconciliation.View v = b.view("S1", d);
        String html = ClaimSheet.html(v, "INR", d);
        assertTrue(html.contains("&lt;b&gt;Shop&lt;/b&gt;"));
        assertFalse(html.contains("<b>Shop"));
        assertFalse(html.contains("Tiny"));          // earned nothing, not claimed
        assertTrue(html.contains("CIR/2026/101"));
        assertTrue(html.contains("₹240.00"));
        String csv = ClaimSheet.csv(v, "INR");
        assertEquals("scheme,circular,group,date,net_units,net_value,earned,claim\n"
                + "S1,CIR/2026/101,A1 · <b>Shop</b>,2026-10-03,120,12000.00,slab 1,240.00\n", csv);
        assertTrue(ClaimSheet.register(b.views(d)).contains(",To lodge,240.00,0.00,0.00,240.00,0.00,"));
    }

    @Test
    void csvCellsAreQuotedAndFormulaSafe() {
        assertEquals("\"a,b\"", ClaimSheet.csvCell("a,b"));
        assertEquals("'=SUM(A1)", ClaimSheet.csvCell("=SUM(A1)"));
        assertEquals("-12.50", ClaimSheet.csvCell("-12.50"));
        assertEquals("\"say \"\"hi\"\"\"", ClaimSheet.csvCell("say \"hi\""));
    }

    @Test
    void describesTerms() {
        Scheme s = Fixtures.scheme("S1", Fixtures.valueSlabs(Scheme.Scope.RETAILER));
        assertEquals("Slabs on value: from ₹10,000.00 of value: 2% of value; from ₹25,000.00 of value: 3% of value"
                + " — per retailer, over the period", ClaimSheet.terms(s, "INR"));
        assertEquals("Buy 10 get 1 free, reimbursed at ₱32.50 per free unit — per invoice",
                ClaimSheet.terms(Fixtures.scheme("S2", Fixtures.buy10get1()), "PHP"));
    }
}
