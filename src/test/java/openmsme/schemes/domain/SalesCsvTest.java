package openmsme.schemes.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class SalesCsvTest {

    @Test
    void groupsRowsIntoInvoicesAndPutsReturnsLast() {
        String csv = "﻿Date,Invoice,Retailer,SKU,Qty,Value,Return_Of\r\n"
                + "2026-10-05,R-1,,CLG-A,2,200,INV-1\r\n"
                + "2026-10-03,INV-1,\"Sri Ganesh Stores, Hebbal\",CLG-A,10,\"1,000.50\",\r\n"
                + "2026-10-03,INV-1,\"Sri Ganesh Stores, Hebbal\",CLG-B,5,250,\r\n"
                + "\r\n";
        List<Sale> sales = SalesCsv.parse(csv);
        assertEquals(2, sales.size());
        Sale inv = sales.get(0);
        assertEquals("INV-1", inv.invoiceNo());
        assertEquals("Sri Ganesh Stores, Hebbal", inv.retailer());
        assertEquals(2, inv.lines().size());
        assertEquals(100_050, inv.valueOf("CLG-A"));
        assertTrue(sales.get(1).isReturn());
    }

    @Test
    void reportsTheRowThatIsWrong() {
        String head = "invoice,date,retailer,sku,qty,value\n";
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> SalesCsv.parse(head + "I1,2026-10-01,X,A,1,10\nI2,01/10/2026,X,A,1,10\n"));
        assertTrue(e.getMessage().startsWith("row 3:"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> SalesCsv.parse(head + "I1,2026-10-01,X,A,1.5,10\n"));
        assertThrows(IllegalArgumentException.class,
                () -> SalesCsv.parse(head + "I1,2026-10-01,X,A,1,10\nI1,2026-10-02,X,B,1,10\n"));
        assertThrows(IllegalArgumentException.class, () -> SalesCsv.parse("invoice,date,sku,qty\nI1,2026-10-01,A,1\n"));
        assertThrows(IllegalArgumentException.class, () -> SalesCsv.parse(head));
        assertThrows(IllegalArgumentException.class, () -> SalesCsv.parse(head + "I1,2026-10-01,\"X,A,1,10\n"));
    }
}
