package openmsme.schemes.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import openmsme.schemes.domain.Book;
import openmsme.schemes.domain.CreditNote;
import openmsme.schemes.domain.Sale;
import openmsme.schemes.domain.Scheme;
import openmsme.schemes.domain.Settings;

class StoreTest {

    @TempDir
    Path dir;

    private static final LocalDate FROM = LocalDate.of(2026, 10, 1);
    private static final LocalDate TO = LocalDate.of(2026, 10, 31);

    private static Scheme.Terms terms() {
        return new Scheme.Terms("Colgate", "CIR-1", "Oct push", FROM, TO, LocalDate.of(2026, 11, 30), List.of("CLG-*"),
                Scheme.Mechanic.SLAB, Scheme.Basis.VALUE, Scheme.Scope.RETAILER,
                List.of(new Scheme.Slab(100_000, Scheme.Payout.PERCENT, 250)), 0, 0, 0, 500_000, "note");
    }

    @Test
    void openingAMissingFileCreatesNothing() throws IOException {
        Path f = dir.resolve("data.json");
        Store s = Store.open(f);
        assertEquals(0, (int) s.read(b -> b.schemes().size()));
        assertFalse(Files.exists(f));
    }

    @Test
    void everythingSurvivesASaveAndReload() throws IOException {
        Path f = dir.resolve("data.json");
        Store s = Store.open(f);
        LocalDate nov = LocalDate.of(2026, 11, 3);
        s.update(b -> {
            b.addScheme(terms());
            b.postSale(new Sale("I1", FROM.plusDays(2), "Shop", "", List.of(new Sale.Line("CLG-A", 10, 200_000))));
            b.postSale(new Sale("R1", FROM.plusDays(5), "", "I1", List.of(new Sale.Line("CLG-A", 1, 20_000))));
            b.lodge("S1", "CLM-1", nov, null, "", nov);
            b.addNote("Colgate", "CN-1", nov, CreditNote.Kind.TAX, 4_000, 720,
                    List.of(new CreditNote.Allocation("S1", 4_000)), "");
            b.close("S1", "accepted");
            b.setSettings(new Settings("PHP", 100, 10, 45));
        });
        String before = s.read((Book b) -> Json.write(Codec.book(b)));
        Store again = Store.open(f);
        assertEquals(before, again.read((Book b) -> Json.write(Codec.book(b))));
        assertEquals(4_500, (long) again.read(b -> b.view("S1", nov).lodged()));
        assertTrue((boolean) again.read(b -> b.scheme("S1").closed()));
        assertEquals("PHP", again.read(b -> b.settings().currency()));
    }

    @Test
    void aRefusedChangeLeavesMemoryAndDiskAsTheyWere() throws IOException {
        Path f = dir.resolve("data.json");
        Store s = Store.open(f);
        s.update(b -> b.addScheme(terms()));
        String disk = Files.readString(f);
        assertThrows(IllegalArgumentException.class, () -> s.update(b -> {
            b.postSale(new Sale("I1", FROM, "Shop", "", List.of(new Sale.Line("CLG-A", 1, 100))));
            b.addScheme(terms()); // duplicate circular: refused after the sale was added
        }));
        assertEquals(0, (int) s.read(b -> b.sales().size()));
        assertEquals(disk, Files.readString(f));
    }

    @Test
    void aDamagedFileIsReportedNotOverwritten() throws IOException {
        Path f = dir.resolve("data.json");
        Files.writeString(f, "{\"schemes\": [");
        IOException e = assertThrows(IOException.class, () -> Store.open(f));
        assertTrue(e.getMessage().contains("could not be read"));
    }
}
