package ged.model;

import ged.gedcom.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// A dated/placed fact on a person or family (birth, marriage, residence...).
public record Event(String tag, String type, GedDate date, String place, String detail, Node node) {

    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("BIRT", "Born"), Map.entry("CHR", "Christened"), Map.entry("BAPM", "Baptised"),
            Map.entry("DEAT", "Died"), Map.entry("BURI", "Buried"), Map.entry("CREM", "Cremated"),
            Map.entry("ADOP", "Adopted"), Map.entry("BARM", "Bar mitzvah"), Map.entry("BASM", "Bas mitzvah"),
            Map.entry("CONF", "Confirmed"), Map.entry("FCOM", "First communion"), Map.entry("ORDN", "Ordained"),
            Map.entry("NATU", "Naturalised"), Map.entry("EMIG", "Emigrated"), Map.entry("IMMI", "Immigrated"),
            Map.entry("CENS", "Census"), Map.entry("PROB", "Probate"), Map.entry("WILL", "Will"),
            Map.entry("GRAD", "Graduated"), Map.entry("RETI", "Retired"), Map.entry("RESI", "Residence"),
            Map.entry("OCCU", "Occupation"), Map.entry("EDUC", "Education"), Map.entry("RELI", "Religion"),
            Map.entry("TITL", "Title"), Map.entry("NATI", "Nationality"), Map.entry("DSCR", "Description"),
            Map.entry("PROP", "Property"), Map.entry("NCHI", "Children"), Map.entry("NMR", "Marriages"),
            Map.entry("MARR", "Married"), Map.entry("DIV", "Divorced"), Map.entry("ENGA", "Engaged"),
            Map.entry("MARB", "Banns"), Map.entry("MARC", "Marriage contract"), Map.entry("MARL", "Marriage licence"),
            Map.entry("MARS", "Marriage settlement"), Map.entry("ANUL", "Annulled"), Map.entry("DIVF", "Divorce filed"),
            Map.entry("EVEN", "Event"), Map.entry("FACT", "Fact"));

    /// Tags that are facts/events when they appear at level 1 of INDI or FAM.
    public static boolean isEventTag(String tag) {
        return LABELS.containsKey(tag);
    }

    static Event of(Node n) {
        var addr = n.first("ADDR").map(a -> joinAddress(a)).orElse("");
        var place = n.text("PLAC");
        if (place.isEmpty()) place = addr;
        return new Event(n.tag(), n.text("TYPE"), GedDate.parse(n.text("DATE")), place, n.value(), n);
    }

    private static String joinAddress(Node addr) {
        var sb = new StringBuilder(addr.value().replace('\n', ' '));
        for (var t : new String[] {"CITY", "STAE", "CTRY"}) {
            var v = addr.text(t);
            if (!v.isEmpty() && !sb.toString().contains(v)) sb.append(sb.isEmpty() ? "" : ", ").append(v);
        }
        return sb.toString();
    }

    public String label() {
        return LABELS.getOrDefault(tag, tag);
    }

    public boolean isEmpty() {
        return date.isEmpty() && place.isEmpty() && detail.isEmpty() && type.isEmpty();
    }

    /// Events in date order, as `show`, the web app and the desktop app list
    /// them. Files list them in any order (often grouped by kind: all
    /// residences, then the rest).
    ///
    /// - A less precise date ties with a more precise one it could be: `1979`
    ///   keeps its place in the file next to `14 MAR 1979`.
    /// - An undated event stays after the event before it in the file; an
    ///   undated birth stays first.
    /// - On the same date, death comes after everything else, and burial or
    ///   cremation after death: an occupation or residence recorded in a death
    ///   act is his life up to then, not after it.
    ///
    /// Each dated event carries the undated ones after it; the runs are then
    /// insertion-sorted, which is stable and needs no total order.
    public static List<Event> chronological(List<Event> events) {
        var runs = new ArrayList<List<Event>>();
        for (var e : events) {
            boolean dated = e.date().hasYear();
            if (runs.isEmpty() || dated || e.tag().equals("BIRT")) runs.add(new ArrayList<>());
            runs.getLast().add(e);
        }
        var sorted = new ArrayList<List<Event>>();
        for (var run : runs) {
            int at = sorted.size();
            var d = run.getFirst().date();
            if (!d.hasYear() && run.getFirst().tag().equals("BIRT")) at = 0;
            else if (d.hasYear()) while (at > 0 && before(run.getFirst(), sorted.get(at - 1).getFirst())) at--;
            sorted.add(at, run);
        }
        return sorted.stream().flatMap(List::stream).toList();
    }

    /// Whether dated `e` goes before `prev`: `prev` is surely later, or the
    /// two tie and `prev` ends a life that `e` doesn't end as late.
    private static boolean before(Event e, Event prev) {
        var p = prev.date();
        if (after(p, e.date())) return true;
        return p.hasYear() && !after(e.date(), p) && ending(prev.tag()) > ending(e.tag());
    }

    /// 1 for death, 2 for burial or cremation, 0 for the rest of a life.
    private static int ending(String tag) {
        return switch (tag) {
            case "DEAT" -> 1;
            case "BURI", "CREM" -> 2;
            default -> 0;
        };
    }

    /// Whether `a` is surely later than `b`; an undated `a` (a leading run) never is.
    private static boolean after(GedDate a, GedDate b) {
        if (!a.hasYear()) return false;
        if (a.astronomicalYear() != b.astronomicalYear()) return a.astronomicalYear() > b.astronomicalYear();
        if (a.month() == 0 || b.month() == 0 || a.month() == b.month()) {
            return a.month() != 0 && a.month() == b.month() && a.day() != 0 && b.day() != 0 && a.day() > b.day();
        }
        return a.month() > b.month();
    }
}
