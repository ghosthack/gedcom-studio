package ged.shell;

import ged.edit.Editor;
import ged.gedcom.Node;
import ged.model.Genealogy;
import ged.text.Style;
import ged.vfs.FileSystem;
import ged.vfs.Navigator;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A family's events beyond marriage and divorce (engagement, banns,
/// annulment, census…) and its numbered events (`marriage.2.date`).
class FamilyEventsTest {
    private static final String TREE = """
            0 HEAD
            1 GEDC
            2 VERS 5.5.1
            0 @I1@ INDI
            1 NAME Giuseppe /Verdi/
            1 SEX M
            1 FAMS @F1@
            1 FAMS @F2@
            0 @I2@ INDI
            1 NAME Margherita /Barezzi/
            1 SEX F
            1 FAMS @F1@
            0 @I3@ INDI
            1 NAME Giuseppina /Strepponi/
            1 SEX F
            1 FAMS @F2@
            0 @F1@ FAM
            1 HUSB @I1@
            1 WIFE @I2@
            1 ENGA
            2 DATE 1835
            1 MARR
            2 DATE 4 MAY 1836
            2 PLAC Busseto
            1 CENS
            2 DATE 1838
            0 @F2@ FAM
            1 HUSB @I1@
            1 WIFE @I3@
            1 MARR
            2 DATE 29 AUG 1859
            2 PLAC Collonges
            1 MARR
            2 DATE 1860
            2 SOUR @S1@
            0 @S1@ SOUR
            1 TITL Registers
            0 TRLR
            """;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final Deque<UnaryOperator<String>> editorSteps = new ArrayDeque<>();
    private final List<String> formsShown = new ArrayList<>();
    private Genealogy g;
    private Shell shell;

    private void load() {
        g = Genealogy.of(TREE);
        Editor fake = file -> {
            var form = Files.readString(file);
            formsShown.add(form);
            var edited = editorSteps.removeFirst().apply(form);
            if (edited == null) return false;
            Files.writeString(file, edited);
            return true;
        };
        var ps = new PrintStream(out, true, StandardCharsets.UTF_8);
        shell = new Shell(new Navigator(new FileSystem(g), g.person("I1")), ps, ps, Style.PLAIN, fake);
    }

    private String run(String line) {
        out.reset();
        shell.execute(line);
        return out.toString(StandardCharsets.UTF_8);
    }

    private static UnaryOperator<String> set(String field, String value) {
        return form -> {
            var line = "(?m)^" + field.replace(".", "\\.") + ":.*$";
            return java.util.regex.Pattern.compile(line).matcher(form).find()
                    ? form.replaceAll(line, field + ": " + value)
                    : form + field + ": " + value + "\n";
        };
    }

    /// The family's record below level 0, one `TAG value` per line, indented by level.
    private String record(String id) {
        var sb = new StringBuilder();
        dump(g.family(id).orElseThrow().node(), 0, sb);
        return sb.toString();
    }

    private static void dump(Node n, int depth, StringBuilder sb) {
        for (var c : n.children()) {
            if (c.tag().equals("CHAN")) continue;
            sb.append("  ".repeat(depth)).append(c.tag()).append(c.value().isEmpty() ? "" : " " + c.value()).append('\n');
            dump(c, depth + 1, sb);
        }
    }

    @Test
    void formShowsRecordedEventsAndOffersTheOthers() {
        load();
        editorSteps.add(f -> null);
        run("edit @F1@");
        var form = formsShown.getFirst();
        assertTrue(form.contains("""
                engagement.date:  1835
                engagement.place:
                marriage.date:    4 MAY 1836
                marriage.place:   Busseto

                divorce.date:
                divorce.place:
                divorced:         no

                census.date:      1838
                census.place:

                hidden:           no
                """), form);
        assertTrue(form.contains("#   to add an event, add NAME.date: and NAME.place: lines for any of\n"
                + "#             banns, contract, licence, settlement, filing, annulment,\n"
                + "#             residence\n"), form);
    }

    @Test
    void aPlainFamilyLooksAsBefore() {
        load();
        editorSteps.add(f -> null);
        run("edit @F2@");
        var form = formsShown.getFirst();
        assertTrue(form.contains("""
                marriage.date:    29 AUG 1859
                marriage.place:   Collonges
                marriage.2.date:  1860
                marriage.2.place:

                divorce.date:
                divorce.place:
                divorced:         no
                hidden:           no
                """), form);
    }

    @Test
    void rarerEventsByAssignmentGoWhereProgramsPutThem() {
        load();
        var r = run("edit @F1@ banns=\"apr 1836\" banns.place=Busseto annulled=1840 residence=Milano");
        assertTrue(r.contains("4 changes"), r);
        assertTrue(r.contains("banns.date       (empty) → APR 1836"), r);
        assertTrue(r.contains("residence.place  (empty) → Milano"), r);
        var rec = record("F1");
        assertTrue(rec.startsWith("HUSB @I1@\nWIFE @I2@\nENGA\n  DATE 1835\nMARB\n  DATE APR 1836\n  PLAC Busseto\nMARR\n"), rec);
        assertTrue(rec.contains("ANUL\n  DATE 1840\n"), rec);
        assertTrue(rec.contains("RESI\n  PLAC Milano\n"), rec);
    }

    @Test
    void numberedMarriagesChangeAndAdd() {
        load();
        var r = run("edit @F2@ marriage.2.place=Busseto marriage.3=1870");
        assertTrue(r.contains("marriage.2.place  (empty) → Busseto"), r);
        assertTrue(r.contains("marriage.3.date   (empty) → 1870"), r);
        var rec = record("F2");
        assertTrue(rec.contains("MARR\n  DATE 1860\n  PLAC Busseto\n  SOUR @S1@\nMARR\n  DATE 1870\n"), rec);
        assertTrue(run("edit @F2@ marriage.5=1880").contains("marriage.5: 3 recorded, so the next one is marriage.4"), out.toString());
    }

    @Test
    void anEmptiedEventIsRemoved() {
        load();
        assertTrue(run("edit @F1@ census.date=").contains("census.date  1838 → (removed)"), out.toString());
        assertFalse(record("F1").contains("CENS"), record("F1"));
        assertTrue(run("edit @F2@ marriage.2.date=").contains("1 change"), out.toString());
        assertTrue(record("F2").contains("MARR Y\n  SOUR @S1@\n"), "its source is kept: " + record("F2"));
    }

    @Test
    void editorFormAddsAnEventAsANewLine() {
        load();
        editorSteps.add(set("settlement.date", "1836").andThen(set("engagement.place", "Busseto"))::apply);
        var r = run("edit @F1@");
        assertTrue(r.contains("2 changes"), r);
        var rec = record("F1");
        assertTrue(rec.contains("ENGA\n  DATE 1835\n  PLAC Busseto\nMARS\n  DATE 1836\nMARR\n"), rec);
    }

    @Test
    void fieldsOnTheWrongRecordPointTheWay() {
        load();
        assertTrue(run("edit @F1@ given=Peppino").contains("given is a person field"), out.toString());
        assertTrue(run("edit @I1@ engaged=1835").contains("engaged is a family field: use: edit families/F… engaged=… (one of: F1, F2)"),
                out.toString());
        assertTrue(run("edit @I2@ banns.2.date=1836").contains("banns.2.date is a family field: edit families/F1 banns.2.date=…"),
                out.toString());
        assertEquals(0, g.dirtyCount());
    }

    @Test
    void theHelpListsTheFamilyEvents() {
        load();
        var help = run("help edit");
        assertTrue(help.contains("engagement, banns, contract, licence, settlement, filing, annulment,"), help);
    }
}
