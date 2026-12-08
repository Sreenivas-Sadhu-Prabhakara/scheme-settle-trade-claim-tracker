package openmsme.schemes.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class SchemeTest {

    private static Scheme.Terms with(List<String> skus, List<Scheme.Slab> slabs, LocalDate claimBy) {
        return new Scheme.Terms("Colgate", "", "x", Fixtures.FROM, Fixtures.TO, claimBy, skus,
                Scheme.Mechanic.SLAB, Scheme.Basis.VALUE, Scheme.Scope.INVOICE, slabs, 0, 0, 0, 0, "");
    }

    private static final List<Scheme.Slab> ONE = List.of(new Scheme.Slab(100, Scheme.Payout.PERCENT, 100));

    @Test
    void refusesIncompleteOrInconsistentTerms() {
        Scheme s = new Scheme("S1");
        assertThrows(IllegalArgumentException.class, () -> s.setTerms(with(List.of(), ONE, null)));
        assertThrows(IllegalArgumentException.class, () -> s.setTerms(with(List.of("A*B"), ONE, null)));
        assertThrows(IllegalArgumentException.class, () -> s.setTerms(with(List.of("A"), List.of(), null)));
        assertThrows(IllegalArgumentException.class, () -> s.setTerms(with(List.of("A"), ONE, Fixtures.TO.minusDays(1))));
        assertThrows(IllegalArgumentException.class, () -> s.setTerms(with(List.of("A"),
                List.of(new Scheme.Slab(100, Scheme.Payout.PERCENT, 100), new Scheme.Slab(100, Scheme.Payout.FLAT, 5)), null)));
        assertThrows(IllegalArgumentException.class, () -> new Scheme.Slab(0, Scheme.Payout.FLAT, 1));
        assertThrows(IllegalArgumentException.class, () -> new Scheme.Slab(1, Scheme.Payout.PERCENT, 10_001));
    }

    @Test
    void sortsSlabsAndNormalisesSkus() {
        Scheme s = new Scheme("S1");
        s.setTerms(with(List.of(" clg-a ", "CLG-A", "clg-b*"), List.of(new Scheme.Slab(500, Scheme.Payout.PERCENT, 300),
                new Scheme.Slab(100, Scheme.Payout.PERCENT, 100)), null));
        assertEquals(List.of("CLG-A", "CLG-B*"), s.skus());
        assertEquals(100, s.slabs().get(0).from());
    }

    @Test
    void parsesEnumNamesLeniently() {
        assertEquals(Scheme.Mechanic.BUY_X_GET_Y, Scheme.Mechanic.parse("buy-x-get-y"));
        assertEquals(Scheme.Scope.RETAILER, Scheme.Scope.parse("retailer"));
        assertEquals(Scheme.Payout.PER_UNIT, Scheme.Payout.parse("per unit"));
        assertThrows(IllegalArgumentException.class, () -> Scheme.Basis.parse("weight"));
    }
}
