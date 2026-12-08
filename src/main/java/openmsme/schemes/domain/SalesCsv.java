package openmsme.schemes.domain;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads a sales export — one row per invoice line — into invoices. Columns are
 * found by header name, in any order: {@code invoice, date, retailer, sku, qty,
 * value} and, for returns, {@code return_of}. Value is the taxable line value
 * in rupees or pesos ("1234.50"); dates are YYYY-MM-DD.
 */
public final class SalesCsv {

    private SalesCsv() {
    }

    private static final String[] REQUIRED = {"invoice", "date", "sku", "qty", "value"};

    public static List<Sale> parse(String text) {
        List<List<String>> rows = rows(text);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("the CSV is empty");
        }
        Map<String, Integer> col = new LinkedHashMap<>();
        List<String> header = rows.get(0);
        for (int i = 0; i < header.size(); i++) {
            col.put(header.get(i).trim().toLowerCase(Locale.ROOT).replace(' ', '_'), i);
        }
        for (String r : REQUIRED) {
            if (!col.containsKey(r)) {
                throw new IllegalArgumentException("the CSV header has no \"" + r + "\" column "
                        + "(need invoice, date, retailer, sku, qty, value; optional return_of)");
            }
        }
        Map<String, Builder> invoices = new LinkedHashMap<>();
        for (int n = 1; n < rows.size(); n++) {
            List<String> r = rows.get(n);
            if (r.stream().allMatch(String::isBlank)) {
                continue;
            }
            String where = "row " + (n + 1) + ": ";
            try {
                String inv = cell(r, col, "invoice");
                LocalDate date = date(cell(r, col, "date"));
                String retailer = cell(r, col, "retailer");
                String returnOf = cell(r, col, "return_of");
                Sale.Line line = new Sale.Line(cell(r, col, "sku"), Money.parseUnits(cell(r, col, "qty"), "qty"),
                        Money.parse(cell(r, col, "value"), "value"));
                Builder b = invoices.computeIfAbsent(inv.toUpperCase(Locale.ROOT),
                        k -> new Builder(inv, date, retailer, returnOf));
                if (!b.date.equals(date) || !b.retailer.equalsIgnoreCase(retailer)
                        || !b.returnOf.equalsIgnoreCase(returnOf)) {
                    throw new IllegalArgumentException("invoice " + inv + " has a different date, retailer or return_of "
                            + "than on its earlier rows");
                }
                b.lines.add(line);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + e.getMessage());
            }
        }
        List<Sale> out = new ArrayList<>();
        for (Builder b : invoices.values()) {
            out.add(new Sale(b.invoice, b.date, b.retailer, b.returnOf, b.lines));
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("the CSV has a header but no rows");
        }
        // Sales before returns, so a return in the same file finds its invoice.
        out.sort((a, b) -> Boolean.compare(a.isReturn(), b.isReturn()));
        return out;
    }

    private static final class Builder {
        final String invoice;
        final LocalDate date;
        final String retailer;
        final String returnOf;
        final List<Sale.Line> lines = new ArrayList<>();

        Builder(String invoice, LocalDate date, String retailer, String returnOf) {
            this.invoice = invoice;
            this.date = date;
            this.retailer = retailer;
            this.returnOf = returnOf;
        }
    }

    private static String cell(List<String> r, Map<String, Integer> col, String name) {
        Integer i = col.get(name);
        return i == null || i >= r.size() ? "" : r.get(i).trim();
    }

    private static LocalDate date(String s) {
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("date \"" + s + "\" is not YYYY-MM-DD");
        }
    }

    /** RFC 4180 style: commas, double-quoted fields, "" for a quote inside quotes, CRLF or LF. */
    static List<List<String>> rows(String text) {
        List<List<String>> out = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean quoted = false;
        String t = text == null ? "" : text.replace("﻿", "");
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < t.length() && t.charAt(i + 1) == '"') {
                        f.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    f.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(f.toString());
                f.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < t.length() && t.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(f.toString());
                f.setLength(0);
                out.add(row);
                row = new ArrayList<>();
            } else {
                f.append(c);
            }
        }
        if (quoted) {
            throw new IllegalArgumentException("the CSV has an unclosed quote");
        }
        if (f.length() > 0 || !row.isEmpty()) {
            row.add(f.toString());
            out.add(row);
        }
        return out;
    }
}
