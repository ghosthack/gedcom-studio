package ged.edit;

import ged.gedcom.Node;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/// GEDCOM's catch-all event and fact, `EVEN` and `FACT`, which say what
/// they are in a `TYPE` line: `1 EVEN` / `2 TYPE First communion`, `1 FACT
/// Blue` / `2 TYPE Eye colour`. The forms show an event's type, date and
/// place (`event.type`, `event.date`, `event.place`) and a fact's type and
/// value (`fact.type`, `fact`).
final class Typed {
    private Typed() {}

    static boolean is(String tag) {
        return "EVEN".equals(tag) || "FACT".equals(tag);
    }

    /// Checks what a form leaves of a `tag` record (`after`, by part, as
    /// [RecordEdits#eventParts] gives them): one needs a type, and a fact a
    /// value as well. `noun` names it in messages (`event`, `fact.2`); `ev`
    /// is the record, or null for a new one.
    ///
    /// @return true if nothing is left, so the record goes
    /// @throws IllegalArgumentException with a user-facing message
    static boolean check(String tag, String noun, Map<String, String> after, Node ev) {
        boolean fact = tag.equals("FACT");
        boolean typed = !after.getOrDefault("type", "").isEmpty();
        boolean said = !after.getOrDefault("value", "").isEmpty()
                || !fact && (!after.getOrDefault("date", "").isEmpty() || !after.getOrDefault("place", "").isEmpty());
        if (!typed && !said) {
            // the form shows an event's date and place, but not a fact's
            var shown = fact ? Set.of("TYPE") : Set.of("TYPE", "DATE", "PLAC");
            if (ev != null && ev.children().stream().anyMatch(c -> !shown.contains(c.tag()))) {
                throw new IllegalArgumentException("can't remove the " + noun + ": it has "
                        + (fact ? "a date, place, sources or notes" : "sources or notes") + "; edit the file directly");
            }
            return true;
        }
        if (!typed) {
            throw new IllegalArgumentException(noun + ": " + (fact ? "a fact needs a type, such as 'Eye colour'"
                    : "an event needs a type, such as 'First communion'") + "; set " + noun + ".type");
        }
        if (fact && !said) {
            throw new IllegalArgumentException(noun + ": a fact needs a value as well as a type; to remove it, empty "
                    + noun + ".type too");
        }
        return false;
    }

    /// Checks the plain fields' changes to the first `tag` record (`wanted`,
    /// by part; parts left out are unchanged).
    ///
    /// @throws IllegalArgumentException with a user-facing message
    static void check(Node rec, String tag, String noun, Map<String, String> wanted) {
        var ev = rec.first(tag).orElse(null);
        var after = ev == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<>(RecordEdits.eventParts(ev));
        after.putAll(wanted);
        if (ev != null || after.values().stream().anyMatch(v -> !v.isEmpty())) check(tag, noun, after, ev);
    }

    /// Comment lines for the form, saying how to add the first event or
    /// fact of another kind.
    static String addable(Node rec) {
        var sb = new StringBuilder();
        if (rec.first("EVEN").isEmpty()) {
            sb.append("#   for any other event, add event.type:, event.date: and event.place: lines\n");
        }
        if (rec.first("FACT").isEmpty()) sb.append("#   for any other fact, add fact.type: and fact: lines\n");
        return sb.toString();
    }

    /// Writes the plain fields' changes (`changed`, by part) to the first
    /// `tag` record, made with `create` if there is none, and removes it
    /// when nothing is left ([#check] has let that through).
    static void apply(Node rec, String tag, Map<String, String> changed, Function<Node, Node> create) {
        var ev = rec.first(tag).orElse(null);
        var after = ev == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<>(RecordEdits.eventParts(ev));
        after.putAll(changed);
        if (after.values().stream().allMatch(String::isEmpty)) {
            if (ev != null) rec.remove(ev);
            return;
        }
        RecordEdits.setParts(ev == null ? create.apply(rec) : ev, changed);
    }
}
