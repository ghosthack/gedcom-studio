package ged.shell;

import ged.model.Genealogy;
import ged.text.Style;
import ged.vfs.FileSystem;
import ged.vfs.Navigator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// `show` lists events in date order, the order the web and desktop apps
/// use (`Event.chronological`, whose rules `ViewsTest` covers). Tomás's
/// facts were typed in backwards; his occupation, undated, follows the
/// residence it was written after.
class EventOrderTest {
    static final String GED = """
            0 HEAD
            0 @I1@ INDI
            1 NAME Tomás Iker /Fábregas/
            1 SEX M
            1 DEAT
            2 DATE 1900
            1 RESI
            2 DATE 1880
            2 PLAC Segovia
            1 OCCU Carpenter
            1 BIRT
            2 DATE 3 JUN 1850
            1 FAMS @F1@
            0 @I2@ INDI
            1 NAME Elvira /Cuenca/
            1 SEX F
            1 FAMS @F1@
            0 @F1@ FAM
            1 HUSB @I1@
            1 WIFE @I2@
            1 DIV
            2 DATE 1890
            1 MARR
            2 DATE 1875
            1 ENGA
            2 DATE 1874
            0 TRLR
            """;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private Shell shell;

    @BeforeEach
    void setUp() {
        var g = Genealogy.of(GED);
        var ps = new PrintStream(out, true, StandardCharsets.UTF_8);
        shell = new Shell(new Navigator(new FileSystem(g), g.person("I1")), ps, ps, Style.PLAIN);
    }

    private String run(String line) {
        out.reset();
        shell.execute(line);
        return out.toString(StandardCharsets.UTF_8);
    }

    /// The labels, in the order their lines appear in `text`.
    private static void assertOrder(List<String> labels, String text) {
        var found = text.lines().map(String::strip)
                .flatMap(l -> labels.stream().distinct().filter(lab -> l.startsWith(lab + " ")))
                .toList();
        assertEquals(labels, found, text);
    }

    @Test
    void personEventsByDate() {
        assertOrder(List.of("Born", "Residence", "Occupation", "Died"), run("show"));
    }

    @Test
    void familyEventsByDateOnTheFamilyAndOnEachSpouse() {
        var expected = List.of("Engaged", "Married", "Divorced");
        assertOrder(expected, run("show /families/F1"));
        assertOrder(expected, run("show"));
        assertOrder(expected, run("show /people/I2"));
    }

    /// Mariano's occupation and address come from his death act, so they
    /// carry his date of death; they are his life up to it, not after it.
    @Test
    void deathAndBurialComeLastOnTheirDay() {
        var g = Genealogy.of("""
                0 HEAD
                0 @I1@ INDI
                1 NAME Mariano /Lombardo/
                1 BIRT
                2 DATE 8 JUN 1892
                1 BURI
                2 DATE 8 JUN 1946
                1 DEAT
                2 DATE 8 JUN 1946
                2 PLAC Allison Bell 770, Quilmes
                1 OCCU Carpintero
                2 DATE 8 JUN 1946
                1 RESI
                2 DATE 1946
                2 PLAC José C. Matienzo 54, Quilmes
                1 RESI
                2 DATE 9 JUN 1946
                2 PLAC Nowhere
                0 TRLR
                """);
        var ps = new PrintStream(out, true, StandardCharsets.UTF_8);
        shell = new Shell(new Navigator(new FileSystem(g), g.person("I1")), ps, ps, Style.PLAIN);
        var r = run("show");
        assertOrder(List.of("Born", "Occupation", "Residence", "Died", "Buried", "Residence"), r);
        assertTrue(r.indexOf("Matienzo") < r.indexOf("Nowhere"), r);
    }

    @Test
    void rawKeepsTheFileOrder() {
        var r = run("show -r");
        assertTrue(r.indexOf("1 DEAT") < r.indexOf("1 BIRT"), r);
    }
}
