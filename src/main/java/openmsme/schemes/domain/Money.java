package openmsme.schemes.domain;

import java.math.BigDecimal;

/**
 * Money is a {@code long} count of minor units (paise or centavos); a percentage
 * is an {@code int} count of basis points. Nothing here uses a binary float.
 */
public final class Money {

    private Money() {
    }

    /** "1,234.5" or "1234.50" to 123450. Refuses more than two decimals and negatives. */
    public static long parse(String text, String field) {
        BigDecimal d = decimal(text, field);
        if (d.scale() > 2) {
            throw new IllegalArgumentException(field + " has more than two decimals: " + text.trim());
        }
        try {
            return d.movePointRight(2).longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(field + " is too large: " + text.trim());
        }
    }

    /** "2.5" (per cent) to 250 basis points. Refuses more than two decimals and anything over 100%. */
    public static int parseRate(String text, String field) {
        BigDecimal d = decimal(text, field);
        if (d.scale() > 2) {
            throw new IllegalArgumentException(field + " allows at most two decimals of a per cent: " + text.trim());
        }
        if (d.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException(field + " cannot be more than 100%");
        }
        return d.movePointRight(2).intValueExact();
    }

    /** A whole, non-negative count such as units sold. */
    public static long parseUnits(String text, String field) {
        BigDecimal d = decimal(text, field);
        if (d.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException(field + " must be a whole number of units: " + text.trim());
        }
        try {
            return d.longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(field + " must be a whole number of units: " + text.trim());
        }
    }

    private static BigDecimal decimal(String text, String field) {
        String t = text == null ? "" : text.trim().replace(",", "");
        if (t.isEmpty()) {
            throw new IllegalArgumentException(field + " is required");
        }
        BigDecimal d;
        try {
            d = new BigDecimal(t);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + " is not a number: " + text.trim());
        }
        if (d.signum() < 0) {
            throw new IllegalArgumentException(field + " cannot be negative");
        }
        return d;
    }

    /** {@code amount × bp / 10000}, rounded half away from zero to the nearest minor unit. */
    public static long percentOf(long amount, int bp) {
        long product = Math.multiplyExact(amount, (long) bp);
        long q = product / 10_000;
        long r = Math.abs(product % 10_000);
        if (r * 2 >= 10_000) {
            q += product < 0 ? -1 : 1;
        }
        return q;
    }

    /** 123450 to "1,234.50"; INR groups in lakhs and crores (12,34,567.00), anything else in thousands. */
    public static String format(long minor, String currency) {
        boolean neg = minor < 0;
        long abs = Math.abs(minor);
        String whole = Long.toString(abs / 100);
        String frac = String.format("%02d", abs % 100);
        String grouped = "INR".equals(currency) ? groupIndian(whole) : groupThousands(whole);
        return (neg ? "-" : "") + grouped + "." + frac;
    }

    /** The amount with its currency symbol. */
    public static String show(long minor, String currency) {
        return symbol(currency) + format(minor, currency);
    }

    public static String symbol(String currency) {
        return "PHP".equals(currency) ? "₱" : "₹";
    }

    /** A rate in basis points as a per cent, e.g. 250 to "2.5%". */
    public static String rate(int bp) {
        return BigDecimal.valueOf(bp).movePointLeft(2).stripTrailingZeros().toPlainString() + "%";
    }

    private static String groupThousands(String s) {
        StringBuilder b = new StringBuilder();
        int n = s.length();
        for (int i = 0; i < n; i++) {
            if (i > 0 && (n - i) % 3 == 0) {
                b.append(',');
            }
            b.append(s.charAt(i));
        }
        return b.toString();
    }

    // 12,34,567: the last three digits, then groups of two.
    private static String groupIndian(String s) {
        if (s.length() <= 3) {
            return s;
        }
        String head = s.substring(0, s.length() - 3);
        StringBuilder b = new StringBuilder();
        int n = head.length();
        for (int i = 0; i < n; i++) {
            if (i > 0 && (n - i) % 2 == 0) {
                b.append(',');
            }
            b.append(head.charAt(i));
        }
        return b.append(',').append(s.substring(s.length() - 3)).toString();
    }
}
