package ged.edit;

import ged.gedcom.Node;
import ged.model.Genealogy;
import ged.model.Person;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

/// The second and later events and facts of a kind in the person form:
/// `residence.2.place`, `census.3.date`, `occupation.2`. `NOUN.N` is the
/// N-th line recorded with the field's tag, in file order; `NOUN.1` is the
/// plain field (`residence.1.place` is `residence.place`).
///
/// A number one past the last recorded adds one (`residence.3.place` when
/// there are two). Emptying a numbered fact removes it, and an event left
/// with no date or place is removed, unless it holds sources or notes, when
/// it is kept as `TAG Y`. The writing is [RecordEdits]'s, as for the apps'
/// event edits.
public final class Numbered {
    private Numbered() {}

    /// The `n`-th (from 1) record of `field`'s tag, for that field's part.
    public record Key(PersonForm.Field field, int n) {
        public String key() {
            return switch (field.part) {
                case DATE -> field.noun() + "." + n + ".date";
                case PLACE -> field.noun() + "." + n + ".place";
                default -> field.noun() + "." + n;
            };
        }

        /// The part of the event it writes: `date`, `place` or `value`.
        String part() {
            return switch (field.part) {
                case DATE -> "date";
                case PLACE -> "place";
                default -> "value";
            };
        }
    }

    /// One change, as shown after an edit: `residence.2.place`, `Lyon` → `Paris`.
    public record Change(String key, String before, String after) {}

    /// Checked changes and the plan that writes them.
    public record Result(List<Change> changes, RecordEdits.Plan plan) {
        public static final Result NONE = new Result(List.of(), RecordEdits.Plan.NONE);
        public boolean isEmpty() { return changes.isEmpty(); }
    }

    private static final Pattern NUMBERED = Pattern.compile("(.+?)\\.?(\\d{1,4})(?:\\.(date|place))?");

    /// Reads `residence.2.place`, `occupation.2`, `census.3` (the date, as
    /// `census` is) and the aliases the plain fields take (`emigrated.2`).
    public static Optional<Key> parse(String name) {
        var n = name.strip().toLowerCase(Locale.ROOT).replace('_', '.').replace('-', '.');
        var m = NUMBERED.matcher(n);
        if (!m.matches()) return Optional.empty();
        int number = Integer.parseInt(m.group(2));
        if (number < 1) return Optional.empty();
        var base = m.group(1) + (m.group(3) == null ? "" : "." + m.group(3));
        return PersonForm.Field.parse(base)
                .filter(f -> f.tag != null)
                .map(f -> new Key(f, number));
    }

    /// A person-form field name: a [PersonForm.Field] (`residence.1.place`
    /// is one), or a [Key] for a second or later record.
    public static Optional<Object> anyField(String name) {
        var plain = PersonForm.Field.parse(name);
        if (plain.isPresent()) return Optional.of(plain.get());
        return parse(name).map(k -> k.n() == 1 ? k.field() : k);
    }

    /// The form key of a field from [#anyField].
    public static String keyOf(Object field) {
        return field instanceof PersonForm.Field f ? f.key : ((Key) field).key();
    }

    /// The records of `tag` on `rec`, in file order.
    static List<Node> recorded(Node rec, String tag) {
        return tag == null ? List.of() : rec.children().stream().filter(c -> c.tag().equals(tag)).toList();
    }

    /// The numbered fields of the second and later records of `field`'s kind,
    /// with their values.
    static Map<String, String> values(Node rec, PersonForm.Field field) {
        var out = new LinkedHashMap<String, String>();
        var all = recorded(rec, PersonForm.recordedTag(rec, field));
        for (int i = 1; i < all.size(); i++) out.put(new Key(field, i + 1).key(), part(all.get(i), field));
        return out;
    }

    /// Every numbered field the person's form shows, with its value.
    public static Map<String, String> values(Person p) {
        var out = new LinkedHashMap<String, String>();
        for (var f : PersonForm.Field.values()) {
            if (f.tag != null) out.putAll(values(p.node(), f));
        }
        return out;
    }

    private static String part(Node ev, PersonForm.Field f) {
        return switch (f.part) {
            case DATE -> ev.text("DATE");
            case PLACE -> ev.text("PLAC");
            default -> ev.value().replace('\n', ' ');
        };
    }

    /// Checks `requested` against the person as they are and, when the form
    /// showed them, against what it showed (`seen`, by [Key#key]; a field
    /// missing from it is not checked). `fields` are the plain-field changes
    /// made with these: a first record they add can be followed by a second.
    ///
    /// @throws Conflict if a requested field was changed meanwhile
    /// @throws IllegalArgumentException with a user-facing message
    public static Result diff(Genealogy g, Person p, Map<String, String> seen, Map<Key, String> requested,
                              List<PersonForm.Change> fields) {
        if (requested.isEmpty()) return Result.NONE;
        var rec = p.node();
        boolean g7 = g.isGedcom7();
        // tag → number → part → value
        var byTag = new LinkedHashMap<String, TreeMap<Integer, Map<Key, String>>>();
        for (var e : requested.entrySet()) {
            var k = e.getKey();
            var tag = PersonForm.recordedTag(rec, k.field());
            if (tag == null) {
                throw new IllegalArgumentException(k.key() + ": this record's christening (CHR) is its baptism; use baptism."
                        + k.n() + (k.field().part == PersonForm.Field.Part.PLACE ? ".place" : ".date"));
            }
            byTag.computeIfAbsent(tag, t -> new TreeMap<>()).computeIfAbsent(k.n(), n -> new LinkedHashMap<>()).put(k, e.getValue());
        }

        var changes = new ArrayList<Change>();
        var ops = new ArrayList<RecordEdits.Op>();
        var stale = new ArrayList<String>();
        for (var t : byTag.entrySet()) {
            var tag = t.getKey();
            var all = recorded(rec, tag);
            int count = all.size();
            boolean firstAdded = count == 0 && fields.stream()
                    .anyMatch(c -> tag.equals(PersonForm.recordedTag(rec, c.field())) && !c.after().isEmpty());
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
                    var noun = parts.keySet().iterator().next().field().noun();
                    if (next == 1) {
                        throw new IllegalArgumentException(noun + "." + n + ": there is no " + noun + " yet; set "
                                + noun + (parts.keySet().iterator().next().field().isAttribute() ? "" : ".date or " + noun + ".place")
                                + " first");
                    }
                    if (n != next) {
                        throw new IllegalArgumentException(noun + "." + n + ": " + (next - 1) + " recorded, so the next one is "
                                + noun + "." + next);
                    }
                    next++;
                    for (var e : parts.entrySet()) {
                        var v = wanted.get(e.getKey().part());
                        if (v != null) changes.add(new Change(e.getKey().key(), "", v));
                    }
                    ops.add(new RecordEdits.Op.Add(tag, wanted));
                }
            }
        }
        if (!stale.isEmpty()) {
            throw new Conflict("changed elsewhere meanwhile: " + String.join("; ", stale) + "; nothing was applied");
        }
        if (ops.isEmpty()) return Result.NONE;
        return new Result(changes, RecordEdits.personEvents(g, p, ops));
    }

    private static void edit(Node ev, String ref, Map<Key, String> parts, Map<String, String> seen, boolean g7,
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
        var noun = key.field().noun() + "." + key.n();
        boolean empty;
        if (key.field().isAttribute()) {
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

    private static String normalize(Key k, String value, String current, boolean g7) {
        var v = Records.clean(value);
        return k.field().part == PersonForm.Field.Part.DATE ? Records.date(k.key(), v, current, g7) : v;
    }

    private static String shown(String v) { return v.isEmpty() ? "empty" : "'" + v + "'"; }
}
