package openmsme.schemes.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void parsesExactly() {
        assertEquals(123_450, Money.parse("1,234.5", "x"));
        assertEquals(10, Money.parse("0.10", "x"));
        assertEquals(100, Money.parse("1", "x"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("1.005", "x"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("-1", "x"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("abc", "x"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse(" ", "x"));
    }

    @Test
    void parsesRatesAndUnits() {
        assertEquals(250, Money.parseRate("2.5", "r"));
        assertEquals(10_000, Money.parseRate("100", "r"));
        assertThrows(IllegalArgumentException.class, () -> Money.parseRate("100.01", "r"));
        assertThrows(IllegalArgumentException.class, () -> Money.parseRate("2.125", "r"));
        assertEquals(12, Money.parseUnits("12.0", "u"));
        assertThrows(IllegalArgumentException.class, () -> Money.parseUnits("1.5", "u"));
    }

    @Test
    void percentRoundsHalfAwayFromZero() {
        assertEquals(2_000, Money.percentOf(100_000, 200));
        assertEquals(1, Money.percentOf(50, 100));   // 0.5 paise rounds up
        assertEquals(0, Money.percentOf(49, 100));
        assertEquals(-1, Money.percentOf(-50, 100));
        assertEquals(37, Money.percentOf(1_234, 300)); // 37.02
    }

    @Test
    void formatsIndianAndThousandsGrouping() {
        assertEquals("12,34,567.89", Money.format(123_456_789, "INR"));
        assertEquals("1,234,567.89", Money.format(123_456_789, "PHP"));
        assertEquals("999.05", Money.format(99_905, "INR"));
        assertEquals("-1,000.00", Money.format(-100_000, "INR"));
        assertEquals("₹1,00,000.00", Money.show(10_000_000, "INR"));
        assertEquals("₱100,000.00", Money.show(10_000_000, "PHP"));
        assertEquals("2.5%", Money.rate(250));
        assertEquals("3%", Money.rate(300));
    }
}
