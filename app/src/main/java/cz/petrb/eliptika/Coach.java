package cz.petrb.eliptika;

/**
 * Logika trénování: volá se jednou za sekundu běžícího tréninku. Nezávisí na Androidu.
 *
 * Odpor 1–8 eliptika neposílá, nastavuje ho uživatel kolečkem a v appce tlačítky.
 * Kouč ho používá k radám („přidej odpor na 5“) a v programech ho na začátku úseku
 * sám přednastaví na doporučenou hodnotu.
 */
public class Coach {

    public interface Voice {
        void say(String text);

        void sayIfQuiet(String text);
    }

    public interface LevelSetter {
        void setLevel(int level);
    }

    public static final int MIN_LEVEL = 1, MAX_LEVEL = 8;

    // Nastavení
    public int hrMax = 180;
    public int reportEverySec = 60;
    public int weightKg = 80;
    public int age = 40;
    public boolean male = true;

    private final Voice voice;
    private final LevelSetter levelSetter;
    private final Phrases ph = new Phrases();

    private Program program;
    private int t;               // uplynulé sekundy
    private int segIdx = -1, segStart = 0;
    private int belowSince = -1, aboveSince = -1, veryHighSince = -1;
    private int lastCorrection = -1000, lastPraise = 0, lastSafety = -1000;
    private long hrSum = 0;
    private int hrCount = 0, hrPeak = 0;
    private double kcal = 0;
    private long levelSum = 0;
    private boolean finished = false;
    private int repeats = 0, lastCorrectionLevel = -1;

    public Coach(Voice voice, LevelSetter levelSetter) {
        this.voice = voice;
        this.levelSetter = levelSetter;
    }

    public void start(Program p) {
        program = p;
        t = 0;
        segIdx = -1;
        segStart = 0;
        belowSince = aboveSince = veryHighSince = -1;
        lastCorrection = -1000;
        lastPraise = 0;
        lastSafety = -1000;
        hrSum = 0;
        hrCount = 0;
        hrPeak = 0;
        kcal = 0;
        levelSum = 0;
        finished = false;
        repeats = 0;
        lastCorrectionLevel = -1;
        if (p.isFree()) {
            voice.say("Volný trénink začíná. Drž tep mezi " + bpm(p.freeLow) + " a " + bpm(p.freeHigh) + ".");
        } else {
            voice.say("Program začíná. Jdeme na to.");
        }
    }

    public boolean isFinished() {
        return finished;
    }

    /**
     * Jedna sekunda tréninku.
     *
     * @param hr      aktuální tep, nebo 0 když není k dispozici
     * @param level   aktuální odpor 1–8
     * @param cadence kroky za minutu z krokoměru, nebo -1
     * @return true, když program právě skončil
     */
    public boolean tick(int hr, int level, int cadence) {
        if (finished) return false;

        // --- Program a úseky ---
        int low, high;
        boolean hard = false;
        if (program.isFree()) {
            low = program.freeLow;
            high = program.freeHigh;
            if (t > 0 && t % 300 == 0) {
                voice.say("Máš za sebou " + Phrases.minutesAcc(t / 60) + ". " + ph.pick(Phrases.MILESTONE));
            }
        } else {
            int idx = program.segmentIndex(t);
            if (idx < 0) {
                finished = true;
                return true;
            }
            Program.Segment s = program.seg(idx);
            if (idx != segIdx) {
                segIdx = idx;
                segStart = t;
                belowSince = aboveSince = -1;
                level = s.resistance;
                levelSetter.setLevel(level);
                String extra = s.hard ? ph.pick(Phrases.HARD_START)
                        : (idx > 0 && s.resistance < program.seg(idx - 1).resistance ? ph.pick(Phrases.EASY_START) : "");
                voice.say(s.name + ". Odpor " + s.resistance + ", na " + Phrases.minutesAcc(Math.max(1, s.seconds / 60)) + ". " + extra);
            }
            int remain = program.segmentEnd(idx) - t;
            if (remain == 10 && idx + 1 < program.size()) {
                Program.Segment n = program.seg(idx + 1);
                voice.say("Za deset sekund " + n.name.toLowerCase() + ", odpor " + n.resistance + ".");
            }
            int total = program.totalSeconds();
            if (t == total / 2 && total >= 600) {
                voice.say("Polovina tréninku je za tebou. " + ph.pick(Phrases.MILESTONE));
            }
            if (total - t == 60) {
                voice.say("Poslední minuta!");
            }
            if (s.hard && remain == 30 && s.seconds >= 90) {
                voice.say("Ještě třicet sekund, vydrž!");
            }
            low = s.zoneLow;
            high = s.zoneHigh;
            hard = s.hard;
        }

        // --- Statistiky ---
        levelSum += level;
        if (hr > 0) {
            hrSum += hr;
            hrCount++;
            hrPeak = Math.max(hrPeak, hr);
            kcal += kcalPerMinute(hr) / 60.0;
        }

        // --- Hlídání tepu ---
        if (hr > 0) {
            int lo = bpm(low), hi = bpm(high);

            // Bezpečnost má přednost před vším.
            if (hr >= hrMax * 0.95) {
                if (veryHighSince < 0) veryHighSince = t;
                if (t - veryHighSince >= 15 && t - lastSafety >= 60) {
                    voice.say("Tep " + hr + " je velmi vysoký. Zpomal a uber odpor.");
                    lastSafety = t;
                    lastCorrection = t;
                }
            } else {
                veryHighSince = -1;
            }

            boolean settled = t - segStart >= (hard ? 45 : 30);
            if (hr < lo) {
                if (belowSince < 0) belowSince = t;
                aboveSince = -1;
            } else if (hr > hi) {
                if (aboveSince < 0) aboveSince = t;
                belowSince = -1;
            } else {
                belowSince = aboveSince = -1;
                repeats = 0;
                if (settled && t - lastPraise >= 120 && t - lastCorrection >= 30) {
                    voice.sayIfQuiet(ph.pick(Phrases.IN_ZONE));
                    lastPraise = t;
                }
            }

            // Když rada nezabírá (odpor se nezměnil), opakuje se čím dál řidčeji.
            if (level != lastCorrectionLevel) repeats = 0;
            int backoff = 45 * Math.min(repeats, 3);
            if (settled && belowSince >= 0 && t - belowSince >= 25 && t - lastCorrection >= 45 + backoff) {
                if (hard) {
                    voice.say("Tep " + hr + ". " + ph.pick(Phrases.PUSH));
                } else if (level < MAX_LEVEL) {
                    voice.say("Tep " + hr + ", to je pod cílem. Přidej odpor na " + (level + 1) + ", nebo zrychli.");
                } else {
                    voice.say("Tep " + hr + ", to je pod cílem. Odpor je na maximu, tak zrychli tempo.");
                }
                lastCorrection = t;
                lastCorrectionLevel = level;
                repeats++;
            }
            if (settled && aboveSince >= 0 && t - aboveSince >= 15 && t - lastCorrection >= 40 + backoff) {
                if (level > MIN_LEVEL) {
                    voice.say("Tep " + hr + ", to je nad cílem. Uber odpor na " + (level - 1) + ".");
                } else {
                    voice.say("Tep " + hr + ", to je nad cílem. Zpomal a dýchej.");
                }
                lastCorrection = t;
                lastCorrectionLevel = level;
                repeats++;
            }
        }

        // --- Pravidelné hlášení ---
        if (reportEverySec > 0 && t > 0 && t % reportEverySec == 0 && t - lastCorrection >= 10) {
            StringBuilder sb = new StringBuilder(Phrases.spokenTime(t)).append(".");
            if (hr > 0) sb.append(" Tep ").append(hr).append(", zóna ").append(zone(hr)).append(".");
            if (cadence > 0) sb.append(" Kadence ").append(cadence).append(".");
            voice.sayIfQuiet(sb.toString());
        }

        t++;
        return false;
    }

    /** Závěrečné shrnutí; zároveň ho přečte nahlas. */
    public String summary() {
        StringBuilder sb = new StringBuilder("Trénink hotov. Čas ").append(Phrases.spokenTime(t)).append(".");
        if (hrCount > 0) {
            sb.append(" Průměrný tep ").append(avgHr()).append(", maximum ").append(hrPeak).append(".");
            sb.append(" Spáleno přibližně ").append(Math.round(kcal)).append(" kilokalorií.");
        }
        if (t > 0) {
            sb.append(" Průměrný odpor ").append(String.format(java.util.Locale.forLanguageTag("cs-CZ"), "%.1f", avgLevel())).append(".");
        }
        sb.append(" ").append(ph.pick(Phrases.FINISH));
        voice.say(sb.toString());
        finished = true;
        return sb.toString();
    }

    // --- Pomocné ---

    public int elapsed() {
        return t;
    }

    public int avgHr() {
        return hrCount == 0 ? 0 : (int) Math.round((double) hrSum / hrCount);
    }

    public int peakHr() {
        return hrPeak;
    }

    public double kcal() {
        return kcal;
    }

    public double avgLevel() {
        return t == 0 ? 0 : (double) levelSum / t;
    }

    public int bpm(int percent) {
        return (int) Math.round(hrMax * percent / 100.0);
    }

    public int zone(int hr) {
        double p = 100.0 * hr / hrMax;
        if (p < 60) return 1;
        if (p < 70) return 2;
        if (p < 80) return 3;
        if (p < 90) return 4;
        return 5;
    }

    /** Popis aktuálního úseku pro displej. */
    public String segmentInfo() {
        if (program == null) return "";
        if (program.isFree()) {
            return "Cíl: " + bpm(program.freeLow) + "–" + bpm(program.freeHigh) + " bpm";
        }
        int idx = program.segmentIndex(Math.max(0, t - 1));
        if (idx < 0) return "Hotovo";
        Program.Segment s = program.seg(idx);
        int remain = program.segmentEnd(idx) - t;
        return s.name + " · odpor " + s.resistance + " · zbývá " + mmss(Math.max(0, remain))
                + "\nCíl: " + bpm(s.zoneLow) + "–" + bpm(s.zoneHigh) + " bpm · celkem zbývá "
                + mmss(Math.max(0, program.totalSeconds() - t));
    }

    public static String mmss(int s) {
        return String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /** Keytel et al. (2005): odhad kcal/min z tepu, hmotnosti a věku. */
    double kcalPerMinute(int hr) {
        double kj = male
                ? (-55.0969 + 0.6309 * hr + 0.1988 * weightKg + 0.2017 * age)
                : (-20.4022 + 0.4472 * hr - 0.1263 * weightKg + 0.074 * age);
        return Math.max(0, kj / 4.184);
    }
}
