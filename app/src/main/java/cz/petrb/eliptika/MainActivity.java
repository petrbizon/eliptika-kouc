package cz.petrb.eliptika;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.List;

public class MainActivity extends Activity implements HrClient.Listener, SensorEventListener {

    private static final int REQ_PERMS = 1;
    private static final int[] ZONE_COLORS = {
            Color.rgb(90, 90, 90),     // bez tepu
            Color.rgb(70, 110, 160),   // Z1
            Color.rgb(50, 140, 90),    // Z2
            Color.rgb(190, 150, 30),   // Z3
            Color.rgb(210, 100, 30),   // Z4
            Color.rgb(190, 40, 40),    // Z5
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private Speaker speaker;
    private HrClient hrClient;
    private Coach coach;
    private List<Program> programs;

    private SensorManager sensorManager;
    private final ArrayDeque<Long> stepTimes = new ArrayDeque<>();
    private int totalSteps = 0;

    private int hr = 0;
    private long lastHrAt = 0;
    private boolean hrLostAnnounced = false;
    private int level = 3;
    private boolean running = false, paused = false;

    private TextView tvStatus, tvHr, tvZone, tvTime, tvInfo, tvCadence, tvLevel;
    private LinearLayout hrBox;
    private Spinner spProgram;
    private Button btnStart, btnStop;

    // ------------------------------------------------------------------ životní cyklus

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("eliptika", MODE_PRIVATE);
        level = prefs.getInt("level", 3);

        speaker = new Speaker(this);
        hrClient = new HrClient(this, this);
        coach = new Coach(new Coach.Voice() {
            @Override
            public void say(String text) {
                speaker.say(text);
            }

            @Override
            public void sayIfQuiet(String text) {
                speaker.sayIfQuiet(text);
            }
        }, this::setLevel);
        loadSettings();
        programs = Program.all();

        buildUi();
        updateLevel();
        requestPermissionsIfNeeded();
        handler.post(tick);
        handler.postDelayed(() -> {
            String p = speaker.getProblem();
            if (p != null) Toast.makeText(this, p, Toast.LENGTH_LONG).show();
        }, 3000);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (sensorManager != null) sensorManager.unregisterListener(this);
        hrClient.disconnect();
        speaker.shutdown();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (running) {
            new AlertDialog.Builder(this)
                    .setMessage("Trénink běží. Opravdu ukončit?")
                    .setPositiveButton("Ukončit", (d, w) -> {
                        stopWorkout();
                        finish();
                    })
                    .setNegativeButton("Zpět", null)
                    .show();
        } else {
            super.onBackPressed();
        }
    }

    // ------------------------------------------------------------------ oprávnění

    private boolean has(String perm) {
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestPermissionsIfNeeded() {
        String[] perms = {
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACTIVITY_RECOGNITION
        };
        boolean all = true;
        for (String p : perms) all &= has(p);
        if (all) {
            onPermissionsReady();
        } else {
            requestPermissions(perms, REQ_PERMS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS) onPermissionsReady();
    }

    private void onPermissionsReady() {
        if (has(Manifest.permission.ACTIVITY_RECOGNITION)) startStepSensor();
        if (!has(Manifest.permission.BLUETOOTH_SCAN) || !has(Manifest.permission.BLUETOOTH_CONNECT)) {
            tvStatus.setText("Bez oprávnění Bluetooth nejde číst tep.");
            return;
        }
        if (!hrClient.isBluetoothOn()) {
            startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
        }
        String addr = prefs.getString("hrAddr", null);
        if (addr != null) {
            hrClient.connect(addr, prefs.getString("hrName", addr));
        } else {
            tvStatus.setText("Klepni na „Snímač tepu“ a vyber hodinky nebo pás.");
        }
    }

    // ------------------------------------------------------------------ krokoměr

    private void startStepSensor() {
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor s = sensorManager == null ? null : sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR);
        if (s != null) {
            sensorManager.registerListener(this, s, SensorManager.SENSOR_DELAY_FASTEST);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() != Sensor.TYPE_STEP_DETECTOR) return;
        stepTimes.addLast(SystemClock.elapsedRealtime());
        if (running && !paused) totalSteps++;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    /** Kroky za minutu z posledních 15 s, nebo -1 když telefon nic nehlásí. */
    private int cadence() {
        long now = SystemClock.elapsedRealtime();
        while (!stepTimes.isEmpty() && now - stepTimes.peekFirst() > 15000) stepTimes.removeFirst();
        if (stepTimes.size() < 3) return -1;
        return stepTimes.size() * 4;
    }

    // ------------------------------------------------------------------ tep

    @Override
    public void onHeartRate(int bpm) {
        hr = bpm;
        lastHrAt = SystemClock.elapsedRealtime();
        hrLostAnnounced = false;
    }

    @Override
    public void onStatus(String text, boolean streaming) {
        tvStatus.setText(text);
    }

    private int freshHr() {
        return SystemClock.elapsedRealtime() - lastHrAt < 5000 ? hr : 0;
    }

    private void chooseHrDevice() {
        if (!has(Manifest.permission.BLUETOOTH_SCAN) || !has(Manifest.permission.BLUETOOTH_CONNECT)) {
            requestPermissionsIfNeeded();
            return;
        }
        if (!hrClient.isBluetoothOn()) {
            startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        }
        AlertDialog wait = new AlertDialog.Builder(this)
                .setMessage("Hledám zařízení… (8 s)\n\nHodinky přepni do režimu měření tepu nebo sportu.")
                .setCancelable(false)
                .show();
        hrClient.disconnect();
        hrClient.scan(8000, list -> {
            wait.dismiss();
            if (list.isEmpty()) {
                Toast.makeText(this, "Nic nenalezeno", Toast.LENGTH_LONG).show();
                return;
            }
            String[] labels = new String[list.size()];
            for (int i = 0; i < list.size(); i++) {
                HrClient.Found f = list.get(i);
                labels[i] = (f.hasHr ? "♥ " : "") + f.name + "  (" + f.rssi + " dBm)";
            }
            new AlertDialog.Builder(this)
                    .setTitle("Vyber snímač tepu (♥ = hlásí tep)")
                    .setItems(labels, (d, which) -> {
                        HrClient.Found f = list.get(which);
                        prefs.edit().putString("hrAddr", f.address).putString("hrName", f.name).apply();
                        hrClient.connect(f.address, f.name);
                    })
                    .setNegativeButton("Zrušit", null)
                    .show();
        });
    }

    // ------------------------------------------------------------------ trénink

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            onTick();
            handler.postDelayed(this, 1000);
        }
    };

    private void onTick() {
        int h = freshHr();
        int cad = cadence();

        if (running && !paused) {
            if (h == 0 && lastHrAt > 0 && hrClient.isWanted() && !hrLostAnnounced) {
                speaker.say("Ztratil jsem signál tepu.");
                hrLostAnnounced = true;
            }
            boolean done = coach.tick(h, level, cad);
            if (done) stopWorkout();
        }

        // displej
        if (h > 0) {
            int z = coach.zone(h);
            tvHr.setText(String.valueOf(h));
            tvZone.setText("Zóna " + z + " · " + Math.round(100.0 * h / coach.hrMax) + " % max");
            hrBox.setBackgroundColor(ZONE_COLORS[z]);
        } else {
            tvHr.setText("--");
            tvZone.setText("bez tepu");
            hrBox.setBackgroundColor(ZONE_COLORS[0]);
        }
        tvCadence.setText(cad > 0
                ? "Kadence " + cad + " /min · kroků " + totalSteps
                : (sensorManager == null ? "Krokoměr: bez oprávnění" : "Kadence: telefon dej do kapsy"));
        if (running) {
            tvTime.setText(Coach.mmss(coach.elapsed()) + (paused ? "  ⏸" : ""));
            tvInfo.setText(coach.segmentInfo());
        }
    }

    private void startOrPause() {
        if (!running) {
            Program p = programs.get(spProgram.getSelectedItemPosition());
            loadSettings();
            totalSteps = 0;
            running = true;
            paused = false;
            coach.start(p);
            spProgram.setEnabled(false);
            btnStart.setText("Pauza");
            btnStop.setEnabled(true);
        } else if (!paused) {
            paused = true;
            speaker.say("Pauza.");
            btnStart.setText("Pokračovat");
        } else {
            paused = false;
            speaker.say("Pokračujeme.");
            btnStart.setText("Pauza");
        }
    }

    private void stopWorkout() {
        if (!running) return;
        running = false;
        paused = false;
        String summary = coach.summary();
        tvInfo.setText(summary.replace(". ", ".\n") + (totalSteps > 0 ? "\nKroků: " + totalSteps : ""));
        spProgram.setEnabled(true);
        btnStart.setText("Start");
        btnStop.setEnabled(false);
    }

    private void setLevel(int l) {
        level = Math.max(Coach.MIN_LEVEL, Math.min(Coach.MAX_LEVEL, l));
        updateLevel();
    }

    private void changeLevel(int delta) {
        int before = level;
        setLevel(level + delta);
        if (level != before) speaker.say("Odpor " + level + ".");
    }

    private void updateLevel() {
        if (tvLevel != null) tvLevel.setText("Odpor " + level);
        if (prefs != null) prefs.edit().putInt("level", level).apply();
    }

    // ------------------------------------------------------------------ nastavení

    private void loadSettings() {
        coach.age = prefs.getInt("age", 40);
        coach.weightKg = prefs.getInt("weight", 80);
        coach.male = prefs.getBoolean("male", true);
        int max = prefs.getInt("hrMax", 0);
        // Tanaka: 208 − 0,7 × věk
        coach.hrMax = max > 0 ? max : (int) Math.round(208 - 0.7 * coach.age);
        coach.reportEverySec = prefs.getInt("report", 60);
    }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 0);
        EditText age = numberField(box, "Věk", prefs.getInt("age", 40));
        EditText weight = numberField(box, "Hmotnost (kg)", prefs.getInt("weight", 80));
        EditText hrMax = numberField(box, "Maximální tep (0 = dopočítat z věku)", prefs.getInt("hrMax", 0));
        EditText report = numberField(box, "Hlášení času a tepu každých … s (0 = vypnuto)", prefs.getInt("report", 60));
        RadioGroup sex = new RadioGroup(this);
        sex.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton m = new RadioButton(this);
        m.setText("muž");
        m.setId(View.generateViewId());
        RadioButton f = new RadioButton(this);
        f.setText("žena");
        f.setId(View.generateViewId());
        sex.addView(m);
        sex.addView(f);
        sex.check(prefs.getBoolean("male", true) ? m.getId() : f.getId());
        box.addView(sex);

        new AlertDialog.Builder(this)
                .setTitle("Nastavení")
                .setView(box)
                .setPositiveButton("Uložit", (d, w) -> {
                    prefs.edit()
                            .putInt("age", parse(age, 40))
                            .putInt("weight", parse(weight, 80))
                            .putInt("hrMax", parse(hrMax, 0))
                            .putInt("report", parse(report, 60))
                            .putBoolean("male", sex.getCheckedRadioButtonId() == m.getId())
                            .apply();
                    loadSettings();
                    Toast.makeText(this, "Max. tep " + coach.hrMax, Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("Test hlasu", (d, w) -> speaker.say("Ahoj, jsem tvůj kouč. Jdeme na to!"))
                .setNegativeButton("Zrušit", null)
                .show();
    }

    private EditText numberField(LinearLayout box, String label, int value) {
        TextView tv = new TextView(this);
        tv.setText(label);
        box.addView(tv);
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(value));
        box.addView(e);
        return e;
    }

    private static int parse(EditText e, int def) {
        try {
            return Integer.parseInt(e.getText().toString().trim());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(18, 18, 18));
        scroll.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 32, 32, 32);
        scroll.addView(root);

        tvStatus = text(root, "", 14, Color.LTGRAY);

        hrBox = new LinearLayout(this);
        hrBox.setOrientation(LinearLayout.VERTICAL);
        hrBox.setGravity(Gravity.CENTER);
        hrBox.setPadding(16, 16, 16, 16);
        root.addView(hrBox, matchWrap(16));
        tvHr = text(hrBox, "--", 96, Color.WHITE);
        tvHr.setTypeface(Typeface.DEFAULT_BOLD);
        tvHr.setGravity(Gravity.CENTER);
        tvZone = text(hrBox, "bez tepu", 20, Color.WHITE);
        tvZone.setGravity(Gravity.CENTER);

        tvTime = text(root, "0:00", 56, Color.WHITE);
        tvTime.setGravity(Gravity.CENTER);
        tvInfo = text(root, "", 16, Color.LTGRAY);
        tvInfo.setGravity(Gravity.CENTER);
        tvCadence = text(root, "", 16, Color.LTGRAY);
        tvCadence.setGravity(Gravity.CENTER);

        LinearLayout lvl = new LinearLayout(this);
        lvl.setGravity(Gravity.CENTER);
        root.addView(lvl, matchWrap(24));
        Button minus = bigButton(lvl, "−", v -> changeLevel(-1));
        tvLevel = text(lvl, "Odpor 3", 36, Color.WHITE);
        tvLevel.setPadding(32, 0, 32, 0);
        Button plus = bigButton(lvl, "+", v -> changeLevel(+1));
        minus.setTextSize(36);
        plus.setTextSize(36);

        spProgram = new Spinner(this);
        ArrayAdapter<Program> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, programs);
        spProgram.setAdapter(ad);
        spProgram.setSelection(Math.min(prefs.getInt("program", 0), programs.size() - 1));
        root.addView(spProgram, matchWrap(24));

        LinearLayout ctl = new LinearLayout(this);
        root.addView(ctl, matchWrap(8));
        btnStart = weightButton(ctl, "Start", v -> {
            prefs.edit().putInt("program", spProgram.getSelectedItemPosition()).apply();
            startOrPause();
        });
        btnStop = weightButton(ctl, "Stop", v -> stopWorkout());
        btnStop.setEnabled(false);

        LinearLayout tools = new LinearLayout(this);
        root.addView(tools, matchWrap(8));
        weightButton(tools, "Snímač tepu", v -> chooseHrDevice());
        weightButton(tools, "Nastavení", v -> showSettings());

        setContentView(scroll);
    }

    private TextView text(LinearLayout parent, String s, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        parent.addView(tv);
        return tv;
    }

    private Button bigButton(LinearLayout parent, String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setOnClickListener(l);
        parent.addView(b, new LinearLayout.LayoutParams(200, 200));
        return b;
    }

    private Button weightButton(LinearLayout parent, String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(20);
        b.setOnClickListener(l);
        parent.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        return b;
    }

    private LinearLayout.LayoutParams matchWrap(int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        return lp;
    }
}
