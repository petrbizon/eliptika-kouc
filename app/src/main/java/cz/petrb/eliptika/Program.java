package cz.petrb.eliptika;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Tréninkový program = posloupnost úseků s doporučeným odporem (1–8) a cílovou tepovou zónou. */
public class Program {

    public static class Segment {
        public final String name;
        public final int seconds;
        public final int resistance;
        /** Cílové pásmo v % maximálního tepu. */
        public final int zoneLow, zoneHigh;
        /** Zátěžový úsek – pod cílem se povzbuzuje, ne radí přidat odpor. */
        public final boolean hard;

        Segment(String name, int minutes, int resistance, int zoneLow, int zoneHigh, boolean hard) {
            this(name, minutes * 60, resistance, zoneLow, zoneHigh, hard, true);
        }

        Segment(String name, int seconds, int resistance, int zoneLow, int zoneHigh, boolean hard, boolean inSeconds) {
            this.name = name;
            this.seconds = seconds;
            this.resistance = resistance;
            this.zoneLow = zoneLow;
            this.zoneHigh = zoneHigh;
            this.hard = hard;
        }
    }

    public final String title;
    private final List<Segment> segments;
    /** Cílové pásmo volného tréninku. */
    public final int freeLow, freeHigh;

    private Program(String title, List<Segment> segments, int freeLow, int freeHigh) {
        this.title = title;
        this.segments = segments;
        this.freeLow = freeLow;
        this.freeHigh = freeHigh;
    }

    public boolean isFree() {
        return segments.isEmpty();
    }

    public int size() {
        return segments.size();
    }

    public Segment seg(int i) {
        return segments.get(i);
    }

    public int totalSeconds() {
        int t = 0;
        for (Segment s : segments) t += s.seconds;
        return t;
    }

    /** Index úseku, do kterého patří sekunda t (od 0), nebo -1 když program skončil. */
    public int segmentIndex(int t) {
        int end = 0;
        for (int i = 0; i < segments.size(); i++) {
            end += segments.get(i).seconds;
            if (t < end) return i;
        }
        return -1;
    }

    /** Sekunda, ve které úsek i končí (exkluzivně). */
    public int segmentEnd(int i) {
        int end = 0;
        for (int k = 0; k <= i; k++) end += segments.get(k).seconds;
        return end;
    }

    @Override
    public String toString() {
        return title;
    }

    public static List<Program> all() {
        List<Program> list = new ArrayList<>();

        list.add(new Program("Volný trénink (zóna 2–3)", Collections.emptyList(), 60, 80));

        List<Segment> z2 = new ArrayList<>();
        z2.add(new Segment("Rozcvička", 5, 2, 50, 65, false));
        z2.add(new Segment("Spalovací tempo", 20, 4, 60, 70, false));
        z2.add(new Segment("Vyklusání", 5, 2, 50, 65, false));
        list.add(new Program("Spalování – zóna 2, 30 min", z2, 0, 0));

        List<Segment> z3 = new ArrayList<>();
        z3.add(new Segment("Rozcvička", 5, 2, 50, 65, false));
        z3.add(new Segment("Kondiční tempo", 30, 5, 70, 80, false));
        z3.add(new Segment("Vyklusání", 5, 2, 50, 65, false));
        list.add(new Program("Kondice – zóna 3, 40 min", z3, 0, 0));

        List<Segment> iv = new ArrayList<>();
        iv.add(new Segment("Rozcvička", 5, 2, 50, 65, false));
        for (int i = 1; i <= 6; i++) {
            iv.add(new Segment("Zátěž " + i + " ze 6", 2, 6, 80, 90, true));
            iv.add(new Segment("Odpočinek", 2, 3, 60, 75, false));
        }
        iv.add(new Segment("Vyklusání", 5, 1, 50, 65, false));
        list.add(new Program("Intervaly 6× 2 min, 34 min", iv, 0, 0));

        List<Segment> hill = new ArrayList<>();
        int[] levels = {2, 3, 4, 5, 6, 7, 8, 6, 4, 2};
        int[] mins = {3, 3, 3, 3, 3, 2, 1, 2, 2, 3};
        for (int i = 0; i < levels.length; i++) {
            String n = i == 0 ? "Rozcvička" : (i == levels.length - 1 ? "Vyklusání"
                    : (levels[i] > levels[i - 1] ? "Do kopce" : "Z kopce"));
            boolean top = levels[i] >= 7;
            hill.add(new Segment(n, mins[i], levels[i], top ? 75 : 55, top ? 90 : 85, top));
        }
        list.add(new Program("Kopec 1→8→2, 25 min", hill, 0, 0));

        return list;
    }
}
