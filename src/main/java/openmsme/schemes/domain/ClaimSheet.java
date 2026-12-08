package openmsme.schemes.domain;

import java.time.LocalDate;
import java.util.List;

/**
 * The claim statement to send the company for one scheme (printable HTML and
 * CSV), and the reconciliation register across every scheme (CSV).
 */
public final class ClaimSheet {

    private ClaimSheet() {
    }

    /** A slab in words, e.g. "from 50,000.00 of value: 2.5% of value". */
    public static String slab(Scheme s, int i, String cur) {
        Scheme.Slab sl = s.slabs().get(i);
        String from = s.basis() == Scheme.Basis.UNITS ? sl.from() + " units" : Money.show(sl.from(), cur) + " of value";
        String pays = switch (sl.payout()) {
            case PERCENT -> Money.rate((int) sl.rate()) + " of value";
            case PER_UNIT -> Money.show(sl.rate(), cur) + " per unit";
            case FLAT -> Money.show(sl.rate(), cur) + " flat";
        };
        return "from " + from + ": " + pays;
    }

    /** The scheme's mechanics in one line. */
    public static String terms(Scheme s, String cur) {
        StringBuilder b = new StringBuilder();
        if (s.mechanic() == Scheme.Mechanic.BUY_X_GET_Y) {
            b.append("Buy ").append(s.buyQty()).append(" get ").append(s.freeQty()).append(" free, reimbursed at ")
                    .append(Money.show(s.freeUnitValue(), cur)).append(" per free unit");
        } else {
            b.append("Slabs on ").append(s.basis() == Scheme.Basis.UNITS ? "units" : "value").append(": ");
            for (int i = 0; i < s.slabs().size(); i++) {
                b.append(i == 0 ? "" : "; ").append(slab(s, i, cur));
            }
        }
        b.append(" — ").append(s.scope().label());
        if (s.cap() > 0) {
            b.append("; capped at ").append(Money.show(s.cap(), cur));
        }
        return b.toString();
    }

    /** What one accrual line earned, in words. */
    public static String earned(Scheme s, Accrual.Line l) {
        if (s.mechanic() == Scheme.Mechanic.BUY_X_GET_Y) {
            return l.free() + " free";
        }
        return l.slab() < 0 ? "below first slab" : "slab " + (l.slab() + 1);
    }

    public static String html(Reconciliation.View v, String cur, LocalDate today) {
        Scheme s = v.scheme();
        StringBuilder b = new StringBuilder();
        b.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'self'; style-src 'self'; script-src 'self'\">\n")
                .append("<title>Claim statement ").append(esc(s.id())).append(" · Scheme Settle</title>\n")
                .append("<script src=\"/assets/theme-init.js\"></script>\n")
                .append("<link rel=\"stylesheet\" href=\"/assets/style.css\">\n")
                .append("<link rel=\"stylesheet\" href=\"/assets/accent.css\">\n")
                .append("<link rel=\"stylesheet\" href=\"/assets/app.css\">\n</head>\n<body class=\"sheet\">\n<main class=\"wrap\">\n");
        b.append("<h1>Trade scheme claim statement</h1>\n<table class=\"meta\">\n");
        meta(b, "Company", s.company());
        meta(b, "Scheme", s.name());
        meta(b, "Circular reference", s.circular().isEmpty() ? "—" : s.circular());
        meta(b, "Valid", s.from() + " to " + s.to());
        meta(b, "Claim by", s.claimBy() == null ? "—" : s.claimBy().toString());
        meta(b, "SKUs covered", String.join(", ", s.skus()));
        meta(b, "Mechanics", terms(s, cur));
        meta(b, "Prepared on", today.toString());
        b.append("</table>\n");

        b.append("<h2>Claim lines</h2>\n<table class=\"index\">\n<thead><tr><th>")
                .append(s.scope() == Scheme.Scope.INVOICE ? "Invoice · retailer" : s.scope() == Scheme.Scope.RETAILER ? "Retailer" : "Group")
                .append("</th>").append(s.scope() == Scheme.Scope.INVOICE ? "<th>Date</th>" : "")
                .append("<th class=\"num\">Net units</th><th class=\"num\">Net value</th><th>Earned</th><th class=\"num\">Claim</th></tr></thead>\n<tbody>\n");
        for (Accrual.Line l : v.accrual().lines()) {
            if (l.amount() == 0) {
                continue;
            }
            b.append("<tr><td>").append(esc(l.label())).append("</td>");
            if (s.scope() == Scheme.Scope.INVOICE) {
                b.append("<td>").append(l.date()).append("</td>");
            }
            b.append("<td class=\"num\">").append(l.units()).append("</td><td class=\"num\">")
                    .append(Money.format(l.value(), cur)).append("</td><td>").append(esc(earned(s, l)))
                    .append("</td><td class=\"num\">").append(Money.format(l.amount(), cur)).append("</td></tr>\n");
        }
        b.append("</tbody>\n</table>\n<table class=\"meta\">\n");
        meta(b, "Total earned", Money.show(v.accrual().gross(), cur));
        if (v.accrual().capped()) {
            meta(b, "After the scheme cap", Money.show(v.accrual().total(), cur));
        }
        meta(b, "Already lodged", Money.show(v.lodged(), cur));
        meta(b, "Earned, not yet lodged", Money.show(v.unlodged(), cur));
        meta(b, "Settled by credit notes", Money.show(v.settled(), cur));
        b.append("</table>\n");
        if (!s.lodgements().isEmpty()) {
            b.append("<h2>Claims lodged</h2>\n<table class=\"index\"><thead><tr><th>Claim</th><th>Date</th><th class=\"num\">Amount</th><th>Note</th></tr></thead><tbody>\n");
            for (Scheme.Lodgement l : s.lodgements()) {
                b.append("<tr><td>").append(esc(l.claimNo())).append("</td><td>").append(l.date())
                        .append("</td><td class=\"num\">").append(Money.format(l.amount(), cur)).append("</td><td>")
                        .append(esc(l.note())).append("</td></tr>\n");
            }
            b.append("</tbody></table>\n");
        }
        if (!v.settlements().isEmpty()) {
            b.append("<h2>Credit notes received</h2>\n<table class=\"index\"><thead><tr><th>Credit note</th><th>Date</th><th class=\"num\">Allocated</th></tr></thead><tbody>\n");
            for (Reconciliation.Settlement st : v.settlements()) {
                b.append("<tr><td>").append(esc(st.number())).append("</td><td>").append(st.date())
                        .append("</td><td class=\"num\">").append(Money.format(st.amount(), cur)).append("</td></tr>\n");
            }
            b.append("</tbody></table>\n");
        }
        b.append("<p class=\"legend\">Values are taxable values before GST/VAT, net of returns. Computed by Scheme Settle "
                + "(Open MSME) from the distributor's own sales records; the company's circular governs.</p>\n");
        b.append("</main>\n</body>\n</html>\n");
        return b.toString();
    }

    public static String csv(Reconciliation.View v, String cur) {
        Scheme s = v.scheme();
        StringBuilder b = new StringBuilder("scheme,circular,group,date,net_units,net_value,earned,claim\n");
        for (Accrual.Line l : v.accrual().lines()) {
            if (l.amount() == 0) {
                continue;
            }
            row(b, s.id(), s.circular(), l.label(), l.date() == null ? "" : l.date().toString(),
                    Long.toString(l.units()), plain(l.value()), earned(s, l), plain(l.amount()));
        }
        return b.toString();
    }

    /** One row per scheme: the register a distributor's accountant reconciles from. */
    public static String register(List<Reconciliation.View> views) {
        StringBuilder b = new StringBuilder(
                "scheme,company,circular,name,valid_from,valid_to,claim_by,status,accrued,lodged,settled,unlodged,shortfall,close_note\n");
        for (Reconciliation.View v : views) {
            Scheme s = v.scheme();
            row(b, s.id(), s.company(), s.circular(), s.name(), s.from().toString(), s.to().toString(),
                    s.claimBy() == null ? "" : s.claimBy().toString(), v.status().label(), plain(v.accrual().total()),
                    plain(v.lodged()), plain(v.settled()), plain(v.unlodged()), plain(v.shortfall()), s.closeNote());
        }
        return b.toString();
    }

    // Exact decimal, no grouping, for spreadsheets.
    private static String plain(long minor) {
        return java.math.BigDecimal.valueOf(minor, 2).toPlainString();
    }

    private static void row(StringBuilder b, String... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                b.append(',');
            }
            b.append(csvCell(cells[i]));
        }
        b.append('\n');
    }

    // Quote when needed, and neutralise a leading = + - @ so a spreadsheet does not run it as a formula.
    static String csvCell(String s) {
        String v = s == null ? "" : s;
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0 && !v.matches("-?[0-9.]+")) {
            v = "'" + v;
        }
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private static void meta(StringBuilder b, String k, String v) {
        b.append("<tr><th>").append(esc(k)).append("</th><td>").append(esc(v)).append("</td></tr>\n");
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : (s == null ? "" : s).toCharArray()) {
            switch (c) {
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '&' -> b.append("&amp;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&#39;");
                default -> b.append(c);
            }
        }
        return b.toString();
    }
}
