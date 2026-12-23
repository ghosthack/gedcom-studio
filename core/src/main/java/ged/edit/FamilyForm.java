package ged.edit;

import ged.gedcom.Node;
import ged.model.Family;
import ged.model.Genealogy;
import ged.text.Style;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/// The editable view of a family: marriage, divorce, the rarer family events
/// (engagement, banns, annulment, census…) and whether person pages hide it,
/// as a `field: value` form like [PersonForm]. The rarer events are shown
/// only when the family has them; a comment lists the others. Who belongs to the family is changed with
/// `link` and `unlink`, not here; the form lists them as comments.
public final class FamilyForm {
    private FamilyForm() {}

    public enum Field {
        ENGAGEMENT_DATE("engagement.date", "ENGA", true, "engaged"),
        ENGAGEMENT_PLACE("engagement.place", "ENGA", true),
        BANNS_DATE("banns.date", "MARB", true, "marriage.banns"),
        BANNS_PLACE("banns.place", "MARB", true),
        CONTRACT_DATE("contract.date", "MARC", true, "marriage.contract"),
        CONTRACT_PLACE("contract.place", "MARC", true),
        LICENCE_DATE("licence.date", "MARL", true, "license", "marriage.licence", "marriage.license"),
        LICENCE_PLACE("licence.place", "MARL", true),
        SETTLEMENT_DATE("settlement.date", "MARS", true, "marriage.settlement"),
        SETTLEMENT_PLACE("settlement.place", "MARS", true),
        MARRIAGE_DATE("marriage.date", "MARR", false),
        MARRIAGE_PLACE("marriage.place", "MARR", false),
        FILING_DATE("filing.date", "DIVF", true, "divorce.filed", "divorcefiled", "divorce.filing"),
        FILING_PLACE("filing.place", "DIVF", true),
        DIVORCE_DATE("divorce.date", "DIV", false),
        DIVORCE_PLACE("divorce.place", "DIV", false),
        DIVORCED("divorced"),
        ANNULMENT_DATE("annulment.date", "ANUL", true, "annulled"),
        ANNULMENT_PLACE("annulment.place", "ANUL", true),
        CENSUS_DATE("census.date", "CENS", true),
        CENSUS_PLACE("census.place", "CENS", true),
        RESIDENCE_DATE("residence.date", "RESI", true),
        RESIDENCE_PLACE("residence.place", "RESI", true),
        /// Any other event or fact, which names itself in a `TYPE` ([Typed]).
        EVENT_TYPE("event.type", "EVEN", true),
        EVENT_DATE("event.date", "EVEN", true, "even"),
        EVENT_PLACE("event.place", "EVEN", true),
        FACT_TYPE("fact.type", "FACT", true),
        FACT("fact", "FACT", true),
        HIDDEN("hidden");

        public final String key;
        /// The GEDCOM tag the field reads and writes, or null.
        final String tag;
        final boolean extra;
        private final List<String> aliases;

        Field(String key) {
            this(key, null, false);
        }

        Field(String key, String tag, boolean extra, String... aliases) {
            this.key = key;
            this.tag = tag;
            this.extra = extra;
            this.aliases = List.of(aliases);
        }

        /// True for the rarer events, which the form shows only when the
        /// family has them.
        public boolean isExtra() { return extra; }

        /// The GEDCOM tag the field reads and writes (`ENGA`), or null.
        public String tag() { return tag; }

        boolean isDate() { return tag != null && key.endsWith(".date"); }

        boolean isPlace() { return tag != null && key.endsWith(".place"); }

        /// `type`, `date`, `place` or `value` (a fact's); null for `divorced` and `hidden`.
        String part() {
            if (tag == null) return null;
            if (key.endsWith(".type")) return "type";
            return isDate() ? "date" : isPlace() ? "place" : "value";
        }

        /// The event the field belongs to: `engagement` for `engagement.date`.
        public String noun() {
            int dot = key.indexOf('.');
            return dot < 0 ? key : key.substring(0, dot);
        }

        /// Accepts the form key plus a few natural aliases for `FIELD=VALUE`.
        /// A rarer event also answers to its noun, its GEDCOM tag and its
        /// verb (`engagement`, `enga`, `engaged` for the date;
        /// `engagementplace`, `engaged.place` for the place).
        public static Optional<Field> parse(String name) {
            var n = name.strip().toLowerCase(Locale.ROOT).replace('_', '.').replace('-', '.');
            var alias = switch (n) {
                case "married", "marriage", "marr", "wed", "wedding", "married.date" -> "marriage.date";
                case "marriageplace", "married.place", "wedding.place" -> "marriage.place";
                case "divorce", "div", "divorcedate" -> "divorce.date";
                case "divorceplace" -> "divorce.place";
                case "residence", "resi", "lived", "address" -> "residence.place";
                case "hide", ".hide" -> "hidden";
                default -> n;
            };
            var exact = Arrays.stream(values()).filter(f -> f.key.equals(alias)).findFirst();
            if (exact.isPresent()) return exact;
            var base = alias.replaceFirst("\\.date$", "");
            var lead = Arrays.stream(values()).filter(f -> f.extra && f.isDate() && f.answersTo(base)).findFirst();
            if (lead.isPresent() || !alias.endsWith("place")) return lead;
            var event = alias.replaceFirst("\\.?place$", "");
            return Arrays.stream(values()).filter(f -> f.extra && f.isDate() && f.answersTo(event)).findFirst()
                    .map(f -> of(f.tag, false));
        }

        private boolean answersTo(String name) {
            return noun().equals(name) || tag.toLowerCase(Locale.ROOT).equals(name) || aliases.contains(name);
        }

        /// The date (or with `place`, the place) field of `tag`.
        static Field of(String tag, boolean date) {
            return Arrays.stream(values()).filter(f -> tag.equals(f.tag) && (date ? f.isDate() : f.isPlace()))
                    .findFirst().orElseThrow();
        }
    }

    public record Change(Field field, String before, String after) {}

    /// Current values, in form order.
    public static Map<Field, String> values(Family f) {
        var n = f.node();
        var v = new LinkedHashMap<Field, String>();
        for (var field : Field.values()) {
            v.put(field, switch (field) {
                case DIVORCED -> n.first("DIV").isPresent() ? "yes" : "no";
                case HIDDEN -> f.hidden() ? "yes" : "no";
                default -> n.first(field.tag).map(ev -> Numbered.part(ev, field.part())).orElse("");
            });
        }
        return v;
    }

    /// The family form's fields as [Numbered] sees them.
    public static final Numbered.Fields<Field> NUMBERED = new Numbered.Fields<>() {
        @Override public Optional<Field> parse(String name) { return Field.parse(name); }
        @Override public List<Field> all() { return List.of(Field.values()); }
        @Override public String key(Field f) { return f.key; }
        @Override public String noun(Field f) { return f.noun(); }
        @Override public String part(Field f) { return f.part(); }
        @Override public String tag(Node rec, Field f) { return f.tag; }
    };

    // ---- the text form ----------------------------------------------------

    public static String render(Genealogy g, Family f, String error) {
        var rec = f.node();
        var sb = new StringBuilder(Records.errorBanner(error));
        sb.append("# Editing ").append(f.key()).append('\n');
        f.husband().flatMap(g::person).ifPresent(p -> sb.append("#   husband   ").append(p.key()).append("  ").append(p.label()).append('\n'));
        f.wife().flatMap(g::person).ifPresent(p -> sb.append("#   wife      ").append(p.key()).append("  ").append(p.label()).append('\n'));
        for (var id : f.children()) {
            g.person(id).ifPresent(p -> sb.append("#   child     ").append(p.key()).append("  ").append(p.label()).append('\n'));
        }
        sb.append("""
                #
                # Change values after the colon; leave a value empty to remove it.
                # Save and quit to apply. Quit without saving (or :cq in vi) to cancel.
                # To change who is in the family, use `link` and `unlink`.
                #
                #   dates     12 JUN 1850 · JUN 1850 · 1850 · ABT 1850 · BEF 1900 · AFT 1900
                #             BET 1800 AND 1810 · FROM 1914 TO 1918 · (free text)
                #             1850-06-12 and "12 june 1850" are converted for you
                #   divorced  yes or no; a divorce date or place implies yes
                #   hidden    yes or no; yes hides the family on person pages (saved as _HIDE Y)
                #   more than one of a kind are numbered in file order: marriage.2.date
                #             is the second marriage's; add a line with the next number
                #             to add another, or empty one to remove it
                """);
        sb.append(addable(rec)).append('\n');
        record Line(String key, String value, int group) {}
        var lines = new ArrayList<Line>();
        for (var e : values(f).entrySet()) {
            var field = e.getKey();
            if (field.extra && rec.first(field.tag).isEmpty()) continue;
            lines.add(new Line(field.key, e.getValue(), group(field)));
            Numbered.after(NUMBERED, rec, field).forEach((k, v) -> lines.add(new Line(k, v, group(field))));
        }
        int width = Math.max(16, lines.stream().mapToInt(l -> l.key.length() + 1).max().orElse(0));
        Line previous = null;
        for (var l : lines) {
            if (previous != null && previous.group != l.group) sb.append('\n');
            sb.append(String.format("%-" + width + "s %s", l.key + ":", l.value).stripTrailing()).append('\n');
            previous = l;
        }
        return sb.toString();
    }

    /// Comment lines naming the rarer events the family doesn't have yet,
    /// which can be added as new lines.
    private static String addable(Node rec) {
        var events = new ArrayList<String>();
        for (var f : Field.values()) {
            if (f.extra && f.isDate() && !Typed.is(f.tag) && rec.first(f.tag).isEmpty()) events.add(f.noun());
        }
        var sb = new StringBuilder();
        if (!events.isEmpty()) {
            sb.append("#   to add an event, add NAME.date: and NAME.place: lines for any of\n")
                    .append(Style.wrap(events, "#             ", 79)).append('\n');
        }
        return sb.append(Typed.addable(rec)).toString();
    }

    /// Before the marriage, the marriage, its end, and where the family lived.
    private static int group(Field f) {
        return switch (f) {
            case FILING_DATE, FILING_PLACE, DIVORCE_DATE, DIVORCE_PLACE, DIVORCED, ANNULMENT_DATE, ANNULMENT_PLACE,
                 HIDDEN -> 1;
            case CENSUS_DATE, CENSUS_PLACE, RESIDENCE_DATE, RESIDENCE_PLACE, EVENT_TYPE, EVENT_DATE, EVENT_PLACE,
                 FACT_TYPE, FACT -> 2;
            default -> 0;
        };
    }

    public static Map<Field, String> parse(String text) {
        return Records.parseForm(text, Field::parse, f -> f.key);
    }

    /// The changes an edited form asks for; lines left as they were are
    /// not requests (see [PersonForm#diffForm]).
    public static List<Change> diffForm(Family f, String text, boolean gedcom7) {
        var requested = parse(text);
        var current = values(f);
        requested.entrySet().removeIf(e -> Records.clean(e.getValue()).equals(current.get(e.getKey())));
        return diff(f, requested, gedcom7);
    }

    /// As [PersonForm#diffForm(Person, Map, String, boolean)], for a family.
    public static List<Change> diffForm(Family now, Map<Field, String> seen, String text, boolean gedcom7) {
        return diff(now, seen, parse(text), gedcom7);
    }

    /// As [#diff(Family, Map, boolean)], for requests made against `seen`.
    ///
    /// @throws Conflict if a requested field was changed meanwhile
    public static List<Change> diff(Family now, Map<Field, String> seen, Map<Field, String> requested, boolean gedcom7) {
        return diff(now, Records.againstSeen(values(now), seen, requested, f -> f.key), gedcom7);
    }

    // ---- validation, diff, apply ------------------------------------------

    /// Validates and normalises `requested`; returns only real changes.
    ///
    /// Dates are written in the file's GEDCOM version (`gedcom7`, else 5.5.1).
    ///
    /// @throws IllegalArgumentException with a user-facing message
    public static List<Change> diff(Family f, Map<Field, String> requested, boolean gedcom7) {
        var current = values(f);
        var wanted = new LinkedHashMap<>(current);
        for (var e : requested.entrySet()) {
            var field = e.getKey();
            var v = Records.clean(e.getValue());
            wanted.put(field, switch (field) {
                case DIVORCED, HIDDEN -> Records.yesNo(field.key, v);
                default -> field.isDate() ? Records.date(field.key, v, current.get(field), gedcom7) : v;
            });
        }

        boolean divorceFacts = !wanted.get(Field.DIVORCE_DATE).isEmpty() || !wanted.get(Field.DIVORCE_PLACE).isEmpty();
        if (divorceFacts && requested.containsKey(Field.DIVORCED) && wanted.get(Field.DIVORCED).equals("no")) {
            throw new IllegalArgumentException("divorced is 'no' but a divorce date or place is given (clear them too: divorce.date= divorce.place=)");
        }
        if (divorceFacts) wanted.put(Field.DIVORCED, "yes");
        if (wanted.get(Field.DIVORCED).equals("no") && current.get(Field.DIVORCED).equals("yes")) {
            var div = f.node().first("DIV");
            if (div.isPresent() && Records.hasDetails(div.get())) {
                throw new IllegalArgumentException("can't remove the divorce: its record has sources or notes; edit the file directly");
            }
        }
        for (var tag : List.of("EVEN", "FACT")) {
            var parts = new LinkedHashMap<String, String>();
            for (var field : Field.values()) {
                if (tag.equals(field.tag) && requested.containsKey(field)) parts.put(field.part(), wanted.get(field));
            }
            if (!parts.isEmpty()) Typed.check(f.node(), tag, tag.equals("EVEN") ? "event" : "fact", parts);
        }
        var changes = new ArrayList<Change>();
        for (var field : Field.values()) {
            if (!wanted.get(field).equals(current.get(field))) changes.add(new Change(field, current.get(field), wanted.get(field)));
        }
        return changes;
    }

    /// Family events go after the partners and before children, notes and
    /// sources, which is where genealogy programs put them.
    private static final List<String> LEADING = List.of("HUSB", "WIFE", "MARR", "MARB", "MARC", "MARL", "MARS", "ENGA");

    /// Inserts a new event line where genealogy programs put it: engagement,
    /// banns and marriage after the partners, the rest after those, all
    /// before the children, notes and sources.
    /// Another `tag` where there is one already goes after the last of them,
    /// so the records of a kind stay in order.
    static Node create(Node rec, String tag) {
        if (rec.first(tag).isPresent()) return rec.insertAfter(List.of(tag), tag, "");
        return switch (tag) {
            case "ENGA", "MARB", "MARC", "MARL", "MARS", "MARR" -> {
                // in the order they happen: after the partners and the steps before this one
                var steps = List.of("ENGA", "MARB", "MARC", "MARL", "MARS", "MARR");
                var after = new java.util.ArrayList<>(List.of("HUSB", "WIFE"));
                after.addAll(steps.subList(0, steps.indexOf(tag) + 1));
                yield rec.insertAfter(after, tag, "");
            }
            default -> rec.insertAfter(java.util.stream.Stream.concat(LEADING.stream(),
                    java.util.stream.Stream.of("DIV", "DIVF", "ANUL", "EVEN", "RESI", "CENS", "FACT")).toList(), tag, "");
        };
    }

    /// Writes `changes` into the family's record and returns the
    /// re-indexed family.
    public static Family apply(Genealogy g, Family f, List<Change> changes) {
        var rec = f.node();
        var after = new LinkedHashMap<Field, String>();
        for (var c : changes) after.put(c.field(), c.after());

        if (after.containsKey(Field.MARRIAGE_DATE) || after.containsKey(Field.MARRIAGE_PLACE)) {
            Records.event(rec, "MARR", n -> n.insertAfter(List.of("HUSB", "WIFE"), "MARR", ""),
                    after.get(Field.MARRIAGE_DATE), after.get(Field.MARRIAGE_PLACE), false);
        }
        var divorced = after.get(Field.DIVORCED);
        if ("no".equals(divorced)) {
            rec.first("DIV").ifPresent(rec::remove);
        } else if (after.containsKey(Field.DIVORCE_DATE) || after.containsKey(Field.DIVORCE_PLACE) || "yes".equals(divorced)) {
            Records.event(rec, "DIV", n -> n.insertAfter(LEADING, "DIV", ""),
                    after.get(Field.DIVORCE_DATE), after.get(Field.DIVORCE_PLACE), true);
        }
        var done = new java.util.HashSet<>(List.of("MARR", "DIV"));
        for (var field : Field.values()) {
            if (field.tag == null || !after.containsKey(field) || !done.add(field.tag)) continue;
            if (Typed.is(field.tag)) {
                var changed = new LinkedHashMap<String, String>();
                for (var t : Field.values()) {
                    if (field.tag.equals(t.tag) && after.containsKey(t)) changed.put(t.part(), after.get(t));
                }
                Typed.apply(rec, field.tag, changed, r -> create(r, field.tag));
                continue;
            }
            Records.event(rec, field.tag, n -> create(n, field.tag), after.get(Field.of(field.tag, true)),
                    after.get(Field.of(field.tag, false)), false);
        }
        var hidden = after.get(Field.HIDDEN);
        if ("no".equals(hidden)) {
            rec.all("_HIDE").toList().forEach(rec::remove);
        } else if ("yes".equals(hidden)) {
            hide(g, rec);
        }
        Records.touch(rec, g.isGedcom7());
        return g.updated(f);
    }

    /// The GEDCOM 7 schema URI that declares `_HIDE` (see the README).
    public static final String HIDE_URI = "https://github.com/ghosthack/gedcom-studio#hidden-families";

    /// Marks the record `1 _HIDE Y`: an existing `_HIDE` line is set to `Y`,
    /// else a new one goes last, before a `CHAN` (which programs keep last).
    /// A GEDCOM 7 file declares the extension tag in its header.
    private static void hide(Genealogy g, Node rec) {
        var existing = rec.first("_HIDE");
        if (existing.isPresent()) existing.get().setValue("Y");
        else rec.insertBefore(List.of("CHAN"), "_HIDE", "Y");
        if (g.isGedcom7()) declareHide(g);
    }

    /// Adds `2 TAG _HIDE <uri>` under the header's `SCHMA` (made after `GEDC`
    /// if there is none), unless `_HIDE` is declared there already. GEDCOM
    /// 5.5.1 needs no declaration for an underscore tag.
    private static void declareHide(Genealogy g) {
        var head = g.header().orElse(null);
        if (head == null) return;
        var schma = head.first("SCHMA").orElse(null);
        if (schma != null && schma.all("TAG").anyMatch(t -> t.value().strip().split("\\s+")[0].equals("_HIDE"))) return;
        if (schma == null) schma = head.insertAfter(List.of("GEDC"), "SCHMA", "");
        schma.insert(Integer.MAX_VALUE, "TAG", "_HIDE " + HIDE_URI);
        g.updated(head);
    }
}
