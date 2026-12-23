package ged.edit;

import ged.gedcom.Node;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;

/// The second and later events and facts of a kind in a person's or a
/// family's form: `residence.2.place`, `census.3.date`, `occupation.2`,
/// `marriage.2.date`, `event.2.type`. `NOUN.N` is the N-th line recorded with the field's
/// tag, in file order; `NOUN.1` is the plain field (`residence.1.place` is
/// `residence.place`).
///
/// A number one past the last recorded adds one (`residence.3.place` when
/// there are two). Emptying a numbered fact removes it, and an event left
/// with no date or place is removed, unless it holds sources or notes, when
/// it is kept as `TAG Y`. The writing is [RecordEdits]'s, as for the apps'
/// event edits.
public final class Numbered {
    private Numbered() {}

    /// What numbering needs to know about a form's fields ([PersonForm#NUMBERED],
    /// [FamilyForm#NUMBERED]).
    public interface Fields<F> {
        /// The plain field a name means, with the form's aliases.
        Optional<F> parse(String name);
        /// Every field, in form order.
        List<F> all();
        String key(F f);
        /// The event or fact the field belongs to: `census` for `census.date`.
        String noun(F f);
        /// `type`, `date`, `place` or `value` (a fact's text); null for a field
        /// that is no part of an event or fact (a name, `deceased`).
        String part(F f);
        /// The tag of the field's records on `rec`, or null where it has none
        /// of its own.
        String tag(Node rec, F f);
        /// Why `key` can't be numbered on `rec`, where [#tag] is null.
        default String untagged(Node rec, F f, String key, int n) {
            return key + ": can't be numbered here";
        }
    }

    /// The `n`-th (from 1) record of `field`'s kind, for that field's part.
    public record Key<F>(F field, int n, String noun, String part) {
        public String key() {
            return part.equals("value") ? noun + "." + n : noun + "." + n + "." + part;
        }
    }

    /// One change, as shown after an edit: `residence.2.place`, `Lyon` → `Paris`.
    public record Change(String key, String before, String after) {}

    /// Checked changes and the plan that writes them.
    public record Result(List<Change> changes, RecordEdits.Plan plan) {
        public static final Result NONE = new Result(List.of(), RecordEdits.Plan.NONE);
        public boolean isEmpty() { return changes.isEmpty(); }
    }

    private static final Pattern NUMBERED = Pattern.compile("(.+?)\\.?(\\d{1,4})(?:\\.(date|place|type))?");

    /// Reads `residence.2.place`, `occupation.2`, `census.3` (the date, as
    /// `census` is) and the aliases the plain fields take (`emigrated.2`).
    public static <F> Optional<Key<F>> parse(Fields<F> fields, String name) {
        var n = name.strip().toLowerCase(Locale.ROOT).replace('_', '.').replace('-', '.');
        var m = NUMBERED.matcher(n);
        if (!m.matches()) return Optional.empty();
        int number = Integer.parseInt(m.group(2));
        if (number < 1) return Optional.empty();
        var base = m.group(1) + (m.group(3) == null ? "" : "." + m.group(3));
        return fields.parse(base).filter(f -> fields.part(f) != null).map(f -> key(fields, f, number));
    }

    private static <F> Key<F> key(Fields<F> fields, F f, int n) {
        return new Key<>(f, n, fields.noun(f), fields.part(f));
    }

    /// A form field name: a plain field (`residence.1.place` is one), or a
    /// [Key] for a second or later record.
    public static <F> Optional<Object> anyField(Fields<F> fields, String name) {
        var plain = fields.parse(name);
        if (plain.isPresent()) return Optional.of(plain.get());
        return parse(fields, name).map(k -> k.n() == 1 ? k.field() : k);
    }

    /// The form key of a field from [#anyField].
    public static <F> String keyOf(Fields<F> fields, Object field) {
        return field instanceof Key<?> k ? k.key() : fields.key(cast(field));
    }

    @SuppressWarnings("unchecked")
    private static <F> F cast(Object field) { return (F) field; }

    /// Splits fields from [#anyField] into the plain ones and the numbered ones.
    @SuppressWarnings("unchecked")
    public static <F> Map<F, String> plain(Map<Object, String> parsed) {
        var out = new LinkedHashMap<F, String>();
        parsed.forEach((f, v) -> { if (!(f instanceof Key<?>)) out.put((F) f, v); });
        return out;
    }

    /// See [#plain].
    @SuppressWarnings("unchecked")
    public static <F> Map<Key<F>, String> numbered(Map<Object, String> parsed) {
        var out = new LinkedHashMap<Key<F>, String>();
        parsed.forEach((f, v) -> { if (f instanceof Key<?> k) out.put((Key<F>) k, v); });
        return out;
    }

    /// The records of `tag` on `rec`, in file order.
    static List<Node> recorded(Node rec, String tag) {
        return tag == null ? List.of() : rec.children().stream().filter(c -> c.tag().equals(tag)).toList();
    }

    /// The numbered fields of the second and later records of `field`'s kind,
    /// with their values.
    static <F> Map<String, String> values(Fields<F> fields, Node rec, F field) {
        var out = new LinkedHashMap<String, String>();
        if (fields.part(field) == null) return out;
        var all = recorded(rec, fields.tag(rec, field));
        for (int i = 1; i < all.size(); i++) out.put(key(fields, field, i + 1).key(), part(all.get(i), fields.part(field)));
        return out;
    }

    /// Every numbered field the form shows, with its value.
    public static <F> Map<String, String> values(Fields<F> fields, Node rec) {
        var out = new LinkedHashMap<String, String>();
        for (var f : fields.all()) out.putAll(values(fields, rec, f));
        return out;
    }

    /// The numbered lines that follow the field `last` in the form: where it
    /// ends its kind (an event's place, a fact), every later record of the
    /// kind, its fields together (`residence.2.date`, `residence.2.place`).
    static <F> Map<String, String> after(Fields<F> fields, Node rec, F last) {
        var tag = fields.tag(rec, last);
        if (fields.part(last) == null || tag == null) return Map.of();
        var kind = fields.all().stream()
                .filter(f -> fields.part(f) != null && fields.noun(f).equals(fields.noun(last)) && tag.equals(fields.tag(rec, f)))
                .toList();
        if (!kind.get(kind.size() - 1).equals(last)) return Map.of();
        var all = recorded(rec, tag);
        var out = new LinkedHashMap<String, String>();
        for (int i = 1; i < all.size(); i++) {
            for (var f : kind) out.put(key(fields, f, i + 1).key(), part(all.get(i), fields.part(f)));
        }
        return out;
    }

    /// An event's or fact's `type`, `date`, `place` or `value`.
    static String part(Node ev, String part) {
        return switch (part) {
            case "type" -> ev.text("TYPE");
            case "date" -> ev.text("DATE");
            case "place" -> ev.text("PLAC");
            default -> ev.value().replace('\n', ' ');
        };
    }

    /// Checks `requested` against the record as it is and, when the form
    /// showed it, against what it showed (`seen`, by [Key#key]; a field
    /// missing from it is not checked). `plainAfter` holds the new values of
    /// the plain fields changed with these: a first record they add can be
    /// followed by a second. `writer` makes the plan from the event edits
    /// ([RecordEdits#personEvents], [RecordEdits#familyEvents]).
    ///
    /// @throws Conflict if a requested field was changed meanwhile
    /// @throws IllegalArgumentException with a user-facing message
    public static <F> Result diff(Node rec, Fields<F> fields, boolean g7, Map<String, String> seen,
                                  Map<Key<F>, String> requested, Map<F, String> plainAfter,
                                  Function<List<RecordEdits.Op>, RecordEdits.Plan> writer) {
        if (requested.isEmpty()) return Result.NONE;
        // tag → number → field → value
        var byTag = new LinkedHashMap<String, TreeMap<Integer, Map<Key<F>, String>>>();
        for (var e : requested.entrySet()) {
            var k = e.getKey();
            var tag = fields.tag(rec, k.field());
            if (tag == null) throw new IllegalArgumentException(fields.untagged(rec, k.field(), k.key(), k.n()));
            byTag.computeIfAbsent(tag, t -> new TreeMap<>()).computeIfAbsent(k.n(), n -> new LinkedHashMap<>()).put(k, e.getValue());
        }

        var changes = new ArrayList<Change>();
        var ops = new ArrayList<RecordEdits.Op>();
        var stale = new ArrayList<String>();
        for (var t : byTag.entrySet()) {
            var tag = t.getKey();
            var all = recorded(rec, tag);
            int count = all.size();
            boolean firstAdded = count == 0 && plainAfter.entrySet().stream()
                    .anyMatch(e -> tag.equals(fields.tag(rec, e.getKey())) && !e.getValue().isEmpty());
            int next = Math.max(count, firstAdded ? 1 : 0) + 1;
            for (var byNumber : t.getValue().entrySet()) {
                int n = byNumber.getKey();
                var parts = byNumber.getValue();
                if (n <= count) {
                    edit(all.get(n - 1), RecordEdits.ref(rec, all.get(n - 1)), parts, seen, g7, changes, ops, stale);
                } else {
                    var wanted = new LinkedHashMap<String, String>();
                    for (var e : parts.entrySet()) {
                        var v = normalize(e.getKey(), e.getValue(), "", g7);
                        if (!v.isEmpty()) wanted.put(e.getKey().part(), v);
                    }
                    if (wanted.isEmpty()) continue; // an empty new line adds nothing
                    var first = parts.keySet().iterator().next();
                    var noun = first.noun();
                    if (next == 1) {
                        var set = Typed.is(tag) ? noun + ".type and " + (tag.equals("FACT") ? noun : noun + ".date")
                                : noun + (first.part().equals("value") ? "" : ".date or " + noun + ".place");
                        throw new IllegalArgumentException(noun + "." + n + ": there is no " + noun + " yet; set " + set + " first");
                    }
                    if (n != next) {
                        throw new IllegalArgumentException(noun + "." + n + ": " + (next - 1) + " recorded, so the next one is "
                                + noun + "." + next);
                    }
                    if (Typed.is(tag)) Typed.check(tag, noun + "." + n, wanted, null);
                    next++;
                    for (var k : parts.keySet()) {
                        var v = wanted.get(k.part());
                        if (v != null) changes.add(new Change(k.key(), "", v));
                    }
                    ops.add(new RecordEdits.Op.Add(tag, wanted));
                }
            }
        }
        if (!stale.isEmpty()) {
            throw new Conflict("changed elsewhere meanwhile: " + String.join("; ", stale) + "; nothing was applied");
        }
        if (ops.isEmpty()) return Result.NONE;
        return new Result(changes, writer.apply(ops));
    }

    private static <F> void edit(Node ev, String ref, Map<Key<F>, String> parts, Map<String, String> seen, boolean g7,
                                 List<Change> changes, List<RecordEdits.Op> ops, List<String> stale) {
        var now = RecordEdits.eventParts(ev);
        var set = new LinkedHashMap<String, String>();
        var rows = new ArrayList<Change>();
        for (var e : parts.entrySet()) {
            var k = e.getKey();
            var current = now.get(k.part());
            var wanted = normalize(k, e.getValue(), current, g7);
            var was = seen.containsKey(k.key()) ? Records.clean(seen.get(k.key())) : null;
            if (was != null && wanted.equals(was)) continue; // typed back as shown
            if (was != null && !current.equals(was) && !current.equals(wanted)) {
                stale.add(k.key() + " is now " + shown(current) + " (was " + shown(was) + ")");
            }
            if (current.equals(wanted)) continue;
            set.put(k.part(), wanted);
            rows.add(new Change(k.key(), current, wanted));
        }
        if (set.isEmpty()) return;
        var after = new LinkedHashMap<>(now);
        after.putAll(set);
        var key = parts.keySet().iterator().next();
        var noun = key.noun() + "." + key.n();
        boolean empty;
        if (Typed.is(ev.tag())) {
            empty = Typed.check(ev.tag(), noun, after, ev);
        } else if (key.part().equals("value")) {
            empty = after.get("value").isEmpty();
            if (empty && !ev.children().isEmpty()) {
                throw new IllegalArgumentException("can't remove the " + noun
                        + ": it has a date, place, sources or notes; edit the file directly");
            }
        } else {
            empty = after.get("date").isEmpty() && after.get("place").isEmpty() && after.get("type").isEmpty()
                    && after.get("value").isEmpty() && !RecordEdits.hasDetails(ev);
        }
        changes.addAll(rows);
        ops.add(empty ? new RecordEdits.Op.Remove(ref, Map.of()) : new RecordEdits.Op.Edit(ref, Map.of(), set));
    }

    private static String normalize(Key<?> k, String value, String current, boolean g7) {
        var v = Records.clean(value);
        return k.part().equals("date") ? Records.date(k.key(), v, current, g7) : v;
    }

    private static String shown(String v) { return v.isEmpty() ? "empty" : "'" + v + "'"; }
}
