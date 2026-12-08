package openmsme.schemes.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/**
 * A posted sales invoice, or a sales return against one. Values are the
 * taxable value (before GST/VAT) in minor units; quantities are whole units.
 *
 * @param returnOf for a return, the invoice number it reverses; empty for a sale
 */
public record Sale(String invoiceNo, LocalDate date, String retailer, String returnOf, List<Line> lines) {

    public record Line(String sku, long qty, long value) {
        public Line {
            sku = Scheme.clean(sku).toUpperCase(Locale.ROOT);
            if (sku.isEmpty()) {
                throw new IllegalArgumentException("every line needs a SKU");
            }
            if (qty <= 0) {
                throw new IllegalArgumentException("line " + sku + ": quantity must be above zero");
            }
            if (value < 0) {
                throw new IllegalArgumentException("line " + sku + ": value cannot be negative");
            }
        }
    }

    public Sale {
        invoiceNo = Scheme.clean(invoiceNo);
        retailer = Scheme.clean(retailer);
        returnOf = Scheme.clean(returnOf);
        if (invoiceNo.isEmpty()) {
            throw new IllegalArgumentException("the invoice number is required");
        }
        if (date == null) {
            throw new IllegalArgumentException("invoice " + invoiceNo + ": the date is required");
        }
        if (returnOf.isEmpty() && retailer.isEmpty()) {
            throw new IllegalArgumentException("invoice " + invoiceNo + ": the retailer is required");
        }
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("invoice " + invoiceNo + " has no lines");
        }
        lines = List.copyOf(lines);
    }

    public boolean isReturn() {
        return !returnOf.isEmpty();
    }

    public long qtyOf(String sku) {
        long q = 0;
        for (Line l : lines) {
            if (l.sku().equals(sku)) {
                q += l.qty();
            }
        }
        return q;
    }

    public long valueOf(String sku) {
        long v = 0;
        for (Line l : lines) {
            if (l.sku().equals(sku)) {
                v += l.value();
            }
        }
        return v;
    }
}
