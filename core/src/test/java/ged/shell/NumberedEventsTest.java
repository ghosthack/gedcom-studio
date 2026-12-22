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

/// The second and later events and facts of a kind, as numbered fields:
/// `residence.2.place`, `occupation.2`.
class NumberedEventsTest {
    private static final String TREE = """
            0 HEAD
            1 GEDC
            2 VERS 5.5.1
            0 @I1@ INDI
            1 NAME Ada /Byron/
            1 SEX F
            1 BIRT
            2 DATE 10 DEC 1815
            1 OCCU Mathematician
            1 OCCU Writer
            2 DATE 1843
            1 RESI
            2 DATE 1820
            2 PLAC London
            1 RESI
            2 DATE 1835
            2 PLAC Ockham
            1 RESI
            2 PLAC Horsley
            2 SOUR @S1@
            1 CENS
            2 DATE 1841
            1 NOTE Analyst.
            0 @S1@ SOUR
            1 TITL Letters
            0 TRLR
            """;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final Deque<UnaryOperator<String>> editorSteps = new ArrayDeque<>();
    private final List<String> formsShown = new ArrayList<>();
    private Genealogy g;
    private Shell shell;

    private void load(String text) {
        g = Genealogy.of(text);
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

    /// The person's record below level 0, one `TAG value` per line, indented by level.
    private String record() {
        var sb = new StringBuilder();
        dump(g.person("I1").orElseThrow().node(), 0, sb);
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
    void formNumbersTheLaterRecordsOfAKind() {
        load(TREE);
        editorSteps.add(f -> null);
        run("edit");
        var form = formsShown.getFirst();
        assertTrue(form.contains("""
                occupation:        Mathematician
                occupation.2:      Writer
                """), form);
        assertTrue(form.contains("""
                residence.date:    1820
                residence.place:   London
                residence.2.date:  1835
                residence.2.place: Ockham
                residence.3.date:
                residence.3.place: Horsley
                """), form);
        assertFalse(form.contains("census.2"), "a single census has no number");
        assertFalse(form.contains("birth.2"), form);
    }

    @Test
    void assignmentsChangeTheSecondAndThird() {
        load(TREE);
        var r = run("edit residence.2.place=Paris residence.3.date=\"abt 1850\" occupation.2=Poet");
        assertTrue(r.contains("Ada Byron  I1  3 changes"), r);
        assertTrue(r.contains("residence.2.place  Ockham → Paris"), r);
        assertTrue(r.contains("residence.3.date   (empty) → ABT 1850"), r);
        assertTrue(r.contains("occupation.2       Writer → Poet"), r);
        var rec = record();
        assertTrue(rec.contains("RESI\n  DATE 1835\n  PLAC Paris\nRESI\n  DATE ABT 1850\n  PLAC Horsley\n  SOUR @S1@\n"), rec);
        assertTrue(rec.contains("OCCU Poet\n  DATE 1843\n"), rec);
        assertTrue(rec.contains("RESI\n  DATE 1820\n  PLAC London\n"), "the first is untouched: " + rec);
    }

    @Test
    void numberOneIsThePlainField() {
        load(TREE);
        assertTrue(run("edit residence.1.place=Westminster").contains("residence.place  London → Westminster"), out.toString());
        assertTrue(run("edit residence.1.place=X residence.place=Y").contains("given twice"), out.toString());
    }

    @Test
    void theNextNumberAddsOneAfterTheOthers() {
        load(TREE);
        var r = run("edit census.2=1851 census.2.place=Ockham occupation.3=Translator");
        assertTrue(r.contains("census.2.date   (empty) → 1851"), r);
        assertTrue(r.contains("occupation.3    (empty) → Translator"), r);
        var rec = record();
        assertTrue(rec.contains("CENS\n  DATE 1841\nCENS\n  DATE 1851\n  PLAC Ockham\n"), rec);
        assertTrue(rec.contains("OCCU Writer\n  DATE 1843\nOCCU Translator\n"), rec);
    }

    @Test
    void aGapInTheNumbersIsRefused() {
        load(TREE);
        var r = run("edit residence.5.place=Rome");
        assertTrue(r.contains("residence.5: 3 recorded, so the next one is residence.4"), r);
        assertTrue(run("edit emigration.2=1850").contains("emigration.2: there is no emigration yet; set emigration.date or emigration.place first"), out.toString());
        assertEquals(0, g.dirtyCount());
    }

    @Test
    void aFirstAndASecondCanBeAddedTogether() {
        load(TREE);
        var r = run("edit emigration=1850 emigration.2=1860");
        assertTrue(r.contains("2 changes"), r);
        var rec = record();
        assertTrue(rec.contains("EMIG\n  DATE 1850\nEMIG\n  DATE 1860\n"), rec);
    }

    @Test
    void emptyingRemovesUnlessThereIsMoreToLose() {
        load(TREE);
        var r = run("edit residence.2.date= residence.2.place=");
        assertTrue(r.contains("residence.2.date   1835 → (removed)"), r);
        var rec = record();
        assertFalse(rec.contains("Ockham"), rec);
        assertTrue(rec.contains("RESI\n  PLAC Horsley\n  SOUR @S1@\n"), "the third is now the second: " + rec);

        // its source is kept: the residence stays as RESI Y
        run("edit residence.2.place=");
        rec = record();
        assertTrue(rec.contains("RESI Y\n  SOUR @S1@\n"), rec);

        // a fact with a date can be changed but not removed
        assertTrue(run("edit occupation.2=").contains("can't remove the occupation.2: it has a date, place, sources or notes"), out.toString());
    }

    @Test
    void editorFormChangesAddsAndRemoves() {
        load(TREE);
        editorSteps.add(set("residence.2.place", "Paris")
                .andThen(set("residence.3.place", ""))
                .andThen(set("occupation.3", "Translator"))::apply);
        var r = run("edit");
        assertTrue(r.contains("3 changes"), r);
        var rec = record();
        assertTrue(rec.contains("PLAC Paris"), rec);
        assertTrue(rec.contains("RESI Y\n  SOUR @S1@\n"), rec);
        assertTrue(rec.contains("OCCU Translator"), rec);
    }

    @Test
    void untouchedNumberedLinesChangeNothing() {
        load(TREE);
        editorSteps.add(set("given", "Augusta Ada"));
        var r = run("edit");
        assertTrue(r.contains("1 change"), r);
    }

    @Test
    void aChangeMadeElsewhereWhileTheFormIsOutIsAConflict() {
        load(TREE);
        editorSteps.add(form -> {
            // another front end moves the second residence meanwhile
            g.person("I1").orElseThrow().node().children().stream().filter(c -> c.tag().equals("RESI")).skip(1).findFirst()
                    .orElseThrow().first("PLAC").orElseThrow().setValue("Bath");
            return set("residence.2.place", "Paris").apply(form);
        });
        editorSteps.add(form -> form); // saved again as it is: the user's value wins
        var r = run("edit");
        assertTrue(formsShown.get(1).contains("residence.2.place is now 'Bath' (was 'Ockham')"), formsShown.get(1));
        assertTrue(r.contains("residence.2.place  Bath → Paris"), r);
    }

    @Test
    void badDatesNameTheNumberedField() {
        load(TREE);
        assertTrue(run("edit residence.2.date=\"31 feb 1835\"").contains("residence.2.date: day 31 is out of range for FEB"), out.toString());
    }

    @Test
    void helpExplainsTheNumbers() {
        load(TREE);
        assertTrue(run("help edit").contains("residence.2.date the second's"), out.toString());
    }
}
