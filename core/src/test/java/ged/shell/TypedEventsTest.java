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
/// GEDCOM's generic events and facts (`EVEN`, `FACT`), which name
/// themselves in a `TYPE`: `event.type`, `event.date`, `fact.type`, `fact`.
class TypedEventsTest {
    private static final String TREE = """
            0 HEAD
            1 GEDC
            2 VERS 5.5.1
            0 @I1@ INDI
            1 NAME Ada /Byron/
            1 SEX F
            1 BIRT
            2 DATE 10 DEC 1815
            1 EVEN
            2 TYPE First communion
            2 DATE 1827
            1 EVEN
            2 TYPE Presentation at court
            2 DATE 1833
            2 SOUR @S1@
            1 DEAT
            2 DATE 27 NOV 1852
            1 FACT Grey
            2 TYPE Eye colour
            1 FAMS @F1@
            0 @I2@ INDI
            1 NAME William /King/
            1 SEX M
            1 FAMS @F1@
            0 @F1@ FAM
            1 HUSB @I2@
            1 WIFE @I1@
            1 MARR
            2 DATE 8 JUL 1835
            0 @S1@ SOUR
            1 TITL Court circular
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

    /// The record below level 0, one `TAG value` per line, indented by level.
    private String record(String id) {
        var sb = new StringBuilder();
        dump((id.startsWith("F") ? g.family(id).orElseThrow().node() : g.person(id).orElseThrow().node()), 0, sb);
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
    void formShowsTypedEventsAndFactsNumbered() {
        load();
        editorSteps.add(f -> null);
        run("edit");
        var form = formsShown.getFirst();
        assertTrue(form.contains("""
                event.type:      First communion
                event.date:      1827
                event.place:
                event.2.type:    Presentation at court
                event.2.date:    1833
                event.2.place:
                """), form);
        assertTrue(form.contains("""
                fact.type:       Eye colour
                fact:            Grey
                """), form);
        assertFalse(form.contains("for any other event"), form);
        assertFalse(form.contains("for any other fact"), form);
        assertFalse(form.contains("lines for any of\n#             event"), form);
    }

    @Test
    void formSaysHowToAddTheFirst() {
        load();
        editorSteps.add(f -> null);
        run("edit @I2@");
        var form = formsShown.getFirst();
        assertTrue(form.contains("#   for any other event, add event.type:, event.date: and event.place: lines\n"
                + "#   for any other fact, add fact.type: and fact: lines\n"), form);
        assertFalse(form.contains("\nevent.date:"), form);
        assertTrue(form.contains("title, nationality\n#   for any other event"), "not in the lists: " + form);
    }

    @Test
    void assignmentsEditAndAdd() {
        load();
        var r = run("edit event.2.place=London fact.2.type=Height fact.2=\"5 ft 6\" event.3.type=Marriage event.3=1835");
        assertTrue(r.contains("event.2.place  (empty) → London"), r);
        assertTrue(r.contains("fact.2         (empty) → 5 ft 6"), r);
        assertTrue(r.contains("event.3.type   (empty) → Marriage"), r);
        var rec = record("I1");
        assertTrue(rec.contains("""
                EVEN
                  TYPE Presentation at court
                  DATE 1833
                  PLAC London
                  SOUR @S1@
                EVEN
                  TYPE Marriage
                  DATE 1835
                DEAT
                """), rec);
        assertTrue(rec.contains("FACT Grey\n  TYPE Eye colour\nFACT 5 ft 6\n  TYPE Height\nFAMS @F1@\n"), rec);
    }

    @Test
    void theFirstOfAKindIsAddedFromPlainFields() {
        load();
        var r = run("edit @I2@ event.type=Knighthood even=1838 fact.type=Seat fact=\"Ockham Park\"");
        assertTrue(r.contains("4 changes"), r);
        var rec = record("I2");
        assertTrue(rec.contains("EVEN\n  TYPE Knighthood\n  DATE 1838\n"), rec);
        assertTrue(rec.contains("FACT Ockham Park\n  TYPE Seat\n"), rec);
    }

    @Test
    void aTypeIsNeeded() {
        load();
        assertTrue(run("edit @I2@ event.date=1838").contains("event: an event needs a type, such as 'First communion'; set event.type"), out.toString());
        assertTrue(run("edit @I2@ fact=Tall").contains("fact: a fact needs a type, such as 'Eye colour'; set fact.type"), out.toString());
        assertTrue(run("edit event.3.date=1840").contains("event.3: an event needs a type"), out.toString());
        assertTrue(run("edit event.type=").contains("event: an event needs a type"), out.toString());
        assertTrue(run("edit fact=").contains("fact: a fact needs a value as well as a type; to remove it, empty fact.type too"), out.toString());
        assertTrue(run("edit @I2@ event.2.type=Knighthood").contains("there is no event yet; set event.type and event.date first"), out.toString());
        assertFalse(record("I2").contains("EVEN"), record("I2"));
    }

    @Test
    void emptyingAllOfOneRemovesIt() {
        load();
        var r = run("edit event.type= event.date= fact.type= fact=");
        assertTrue(r.contains("event.type   First communion → (removed)"), r);
        var rec = record("I1");
        assertFalse(rec.contains("First communion"), rec);
        assertFalse(rec.contains("FACT"), rec);
        assertTrue(rec.contains("Presentation at court"), rec);
        assertTrue(run("edit event.type= event.date=").contains("can't remove the event: it has sources or notes"), out.toString());
    }

    @Test
    void familiesHaveThemToo() {
        load();
        var r = run("edit @F1@ event.type=\"Separation\" event.date=1850 fact.type=Settlement fact=Generous");
        assertTrue(r.contains("4 changes"), r);
        assertTrue(record("F1").contains("MARR\n  DATE 8 JUL 1835\nEVEN\n  TYPE Separation\n  DATE 1850\nFACT Generous\n  TYPE Settlement\n"), record("F1"));
        assertTrue(run("edit @F1@ event.2.type=Reunion event.2.date=1851").contains("event.2.date  (empty) → 1851"), out.toString());
        editorSteps.add(f -> null);
        run("edit @F1@");
        assertTrue(formsShown.getLast().contains("""
                event.type:      Separation
                event.date:      1850
                event.place:
                event.2.type:    Reunion
                event.2.date:    1851
                event.2.place:
                fact.type:       Settlement
                fact:            Generous
                """), formsShown.getLast());
    }

    @Test
    void editorFormAddsOneAsNewLines() {
        load();
        editorSteps.add(set("event.type", "Knighthood").andThen(set("event.date", "1838"))::apply);
        var r = run("edit @I2@");
        assertTrue(r.contains("2 changes"), r);
        assertTrue(record("I2").contains("EVEN\n  TYPE Knighthood\n  DATE 1838\n"), record("I2"));
    }
}
