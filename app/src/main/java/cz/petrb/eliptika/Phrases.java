package cz.petrb.eliptika;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** Povzbudivé hlášky. Stejná hláška se neopakuje dvakrát po sobě. */
public class Phrases {

    static final String[] IN_ZONE = {
            "Paráda, držíš se v zóně.",
            "Takhle je to přesně ono.",
            "Skvělé tempo, jen tak dál.",
            "Jedeš jako hodinky.",
            "Výborně, tep sedí.",
            "Super, tohle je tvoje tempo.",
            "Dobrá práce, vydrž.",
            "Krásně rovnoměrně, pokračuj.",
    };

    static final String[] PUSH = {
            "Do toho, přidej!",
            "Teď je čas zabrat!",
            "Zvládneš to, ještě kousek!",
            "Makej, tohle se počítá!",
            "Vydrž, za chvíli se uleví!",
            "Silné nohy, silná hlava. Zaber!",
    };

    static final String[] HARD_START = {
            "Teď zaber!",
            "Jdeme na to, plný plyn!",
            "Tohle je tvoje chvíle, do toho!",
    };

    static final String[] EASY_START = {
            "Vydýchej se.",
            "Uvolni ramena a dýchej.",
            "Zpomal a nech tep klesnout.",
    };

    static final String[] MILESTONE = {
            "Skvělá práce!",
            "Jen tak dál!",
            "Vedeš si výborně!",
            "To je výkon!",
    };

    static final String[] FINISH = {
            "Výborný výkon, buď na sebe hrdý.",
            "Paráda, tohle se ti povedlo.",
            "Skvělá práce, zasloužíš si odpočinek.",
    };

    private final Random rnd = new Random();
    private final Map<String[], Integer> last = new HashMap<>();

    public String pick(String[] list) {
        Integer prev = last.get(list);
        int i;
        do {
            i = rnd.nextInt(list.length);
        } while (list.length > 1 && prev != null && i == prev);
        last.put(list, i);
        return list[i];
    }

    /** 1 minuta, 2 minuty, 5 minut. */
    public static String minutes(int n) {
        if (n == 1) return "1 minuta";
        if (n >= 2 && n <= 4) return n + " minuty";
        return n + " minut";
    }

    /** Akuzativ pro „máš za sebou …“: 1 minutu, 2 minuty, 5 minut. */
    public static String minutesAcc(int n) {
        if (n == 1) return "1 minutu";
        return minutes(n);
    }

    public static String seconds(int n) {
        if (n == 1) return "1 sekunda";
        if (n >= 2 && n <= 4) return n + " sekundy";
        return n + " sekund";
    }

    /** Mluvený čas: „12 minut“, „12 minut 30 sekund“. */
    public static String spokenTime(int totalSeconds) {
        int m = totalSeconds / 60, s = totalSeconds % 60;
        if (m == 0) return seconds(s);
        if (s == 0) return minutes(m);
        return minutes(m) + " " + seconds(s);
    }
}
