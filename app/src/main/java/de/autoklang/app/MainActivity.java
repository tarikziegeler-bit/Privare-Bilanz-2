package de.autoklang.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import de.autoklang.core.EqOptimizer;
import de.autoklang.core.EqProfile;
import de.autoklang.core.Measurement;
import de.autoklang.core.MeasurementException;
import de.autoklang.core.MeasurementRunner;
import de.autoklang.core.Target;
import java.util.Arrays;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int[] BAND_CHOICES = {Store.TESLA, 2, 3, 5, 7, 10, 13, 0};
    private static final int[] RANGE_CHOICES = {3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 14, 15, 20};

    private enum Screen { HOME, MEASURING, RESULT }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Ui ui;
    private Store store;
    private AudioManager audio;
    private ScrollView scroll;
    private Screen screen = Screen.HOME;
    private TextView outputRow, phaseText, hintText;
    private ProgressBar progress, level;

    // Laufende Messung
    private PhoneAudio io;
    private int run; // Rueckmeldungen aelterer Messungen werden ignoriert
    private AudioFocusRequest focus;
    private int[] stepsDuringMeasurement;
    private boolean remeasure;

    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (screen == Screen.MEASURING) abort("Die Verbindung zum Auto wurde getrennt.");
        }
    };
    private final AudioDeviceCallback devices = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] a) { showOutput(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] a) { showOutput(); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);
        store = new Store(this);
        audio = getSystemService(AudioManager.class);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setOnApplyWindowInsetsListener((v, in) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(b.left, b.top, b.right, b.bottom);
                return WindowInsets.CONSUMED;
            }
            return v.onApplyWindowInsets(in);
        });
        setContentView(scroll);
        if (store.measurement != null) showResult(); else showHome();
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(unplugged, f);
        audio.registerAudioDeviceCallback(devices, main);
        showOutput();
    }

    @Override protected void onStop() {
        super.onStop();
        unregisterReceiver(unplugged);
        audio.unregisterAudioDeviceCallback(devices);
        if (screen == Screen.MEASURING) abort("Die Messung wurde abgebrochen, weil die App in den Hintergrund ging.");
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (screen == Screen.MEASURING) abort(null);
        else if (screen == Screen.RESULT) showHome();
        else super.onBackPressed();
    }

    private LinearLayout page(Screen s) {
        screen = s;
        outputRow = null;
        LinearLayout l = ui.column();
        l.setPadding(ui.px(20), ui.px(16), ui.px(20), ui.px(24));
        scroll.removeAllViews();
        scroll.addView(l, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.scrollTo(0, 0);
        return l;
    }

    // ---------------------------------------------------------------- Start

    private void showHome() {
        LinearLayout l = page(Screen.HOME);
        ui.title(l, "AutoKlang", 30, 0);
        ui.text(l, "Misst den Klang in deinem Auto und sagt dir, wie du den Equalizer einstellst.", 16, Ui.MUTED, 4);

        LinearLayout eq = ui.card(l);
        ui.title(eq, "Dein Autoradio", 18, 0);
        ui.row(eq, "Regler", bandsLabel(store.bands), this::chooseBands);
        if (!store.tesla()) ui.row(eq, "Bereich", "−" + store.maxStep + " bis +" + store.maxStep, this::chooseRange);
        ui.row(eq, "Klang", store.target.label, () -> chooseTarget(this::showHome));
        ui.text(eq, store.tesla() ? "Die Werte erscheinen in dB, genau wie auf deinem Tesla-Bildschirm."
                : "Regler und Bereich findest du im Klangmenü des Radios.", 14, Ui.MUTED, 4);

        LinearLayout prep = ui.card(l);
        ui.title(prep, "Vor der Messung", 18, 0);
        outputRow = ui.row(prep, "Ton läuft über", "", this::openBluetooth);
        showOutput();
        ui.text(prep, store.tesla() ? "1.  Klimaanlage aus, Fenster und Türen zu.\n"
                + "2.  Im Tesla unter Klang alle Regler auf 0, mit dem Pfeil ↺ rechts daneben. Eigene Werte vorher notieren.\n"
                + "3.  „Authentisches Klangumfeld“ auf Aus (nicht Auto), Balance in die Mitte.\n"
                + "4.  Klangeffekte am Handy (Dolby, Mi Sound) aus.\n"
                + "5.  Handy an die Kopfstütze vom Fahrersitz klemmen, Mikrofon (untere Kante) frei. Dann nicht mehr bewegen."
                : "1.  Motor und Lüftung aus, Fenster und Türen zu.\n"
                + "2.  Alle Equalizer-Regler im Radio auf 0. Loudness und Raumklang aus, Balance und Fader mittig.\n"
                + "3.  Klangeffekte am Handy (Dolby, Mi Sound) aus.\n"
                + "4.  Handy auf Kopfhöhe an den Fahrersitz legen oder klemmen, Mikrofon (untere Kante) frei. "
                + "Dann nicht mehr bewegen.", 15, Ui.TEXT, 4);

        ui.button(l, "Messung starten", true, () -> start(false)).setId(R.id.start);
        if (store.measurement != null) ui.button(l, "Letztes Ergebnis", false, this::showResult);
        ui.text(l, "Dauert etwa eine Minute. Du hörst ein Rauschen. Beginne mit leisem Radio. "
                + "Tonaufnahmen werden nicht gespeichert.", 14, Ui.MUTED, 12);
    }

    private static String bandsLabel(int n) {
        return n == Store.TESLA ? "Tesla" : n == 0 ? "Eigene Frequenzen" : n == 2 ? "Bass, Höhen" : n == 3 ? "Bass, Mitten, Höhen" : n + " Regler";
    }

    private void showOutput() {
        if (outputRow == null) return;
        AudioDeviceInfo d = PhoneAudio.currentOutput(audio);
        boolean phone = d == null || PhoneAudio.isPhoneSpeaker(d.getType());
        outputRow.setText(phone ? "Nicht verbunden" : d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                ? "Bluetooth: " + d.getProductName() : "Kabel / Android Auto");
        outputRow.setTextColor(phone ? Ui.WARN : Ui.ACCENT);
    }

    private void openBluetooth() {
        try { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
        catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    private void choose(String title, String[] items, int selected, java.util.function.IntConsumer done) {
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(items, selected, (d, i) -> {
            d.dismiss();
            done.accept(i);
        }).setNegativeButton("Abbrechen", null).show();
    }

    private void chooseBands() {
        String[] items = new String[BAND_CHOICES.length];
        int sel = 0;
        for (int i = 0; i < items.length; i++) {
            items[i] = bandsLabel(BAND_CHOICES[i]);
            if (BAND_CHOICES[i] == store.bands) sel = i;
        }
        choose("Welche Regler hat dein Radio?", items, sel, i -> {
            if (BAND_CHOICES[i] == 0) { editFrequencies(); return; }
            store.bands = BAND_CHOICES[i];
            store.equalizerChanged();
            showHome();
        });
    }

    private void editFrequencies() {
        EditText e = new EditText(this);
        StringBuilder s = new StringBuilder();
        for (double f : store.custom) s.append(s.length() == 0 ? "" : " ").append(Math.round(f));
        e.setText(s);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(ui.px(20), ui.px(8), ui.px(20), 0);
        box.addView(e);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Frequenzen in Hz")
                .setMessage("So wie sie am Radio stehen, mit Leerzeichen getrennt. 2,5 kHz sind 2500.")
                .setView(box).setPositiveButton("Übernehmen", null).setNegativeButton("Abbrechen", null).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                String[] parts = e.getText().toString().trim().split("[\\s,;]+");
                double[] f = new double[parts.length];
                for (int i = 0; i < f.length; i++) f[i] = Double.parseDouble(parts[i]);
                Arrays.sort(f);
                if (f.length > 15) throw new IllegalArgumentException();
                new EqProfile(f, store.maxStep, 1, false);
                store.custom = f;
                store.bands = 0;
                store.equalizerChanged();
                d.dismiss();
                showHome();
            } catch (IllegalArgumentException x) {
                e.setError("Bitte 1 bis 15 verschiedene Zahlen zwischen 20 und 20000 eingeben.");
            }
        });
    }

    private void chooseRange() {
        String[] items = new String[RANGE_CHOICES.length];
        int sel = 0;
        for (int i = 0; i < items.length; i++) {
            items[i] = "−" + RANGE_CHOICES[i] + " bis +" + RANGE_CHOICES[i];
            if (RANGE_CHOICES[i] == store.maxStep) sel = i;
        }
        choose("Wie weit gehen die Regler?", items, sel, i -> {
            store.maxStep = RANGE_CHOICES[i];
            store.equalizerChanged();
            showHome();
        });
    }

    private void chooseTarget(Runnable then) {
        Target[] t = Target.values();
        String[] items = new String[t.length];
        for (int i = 0; i < t.length; i++) items[i] = t[i].label;
        choose("Wie soll es klingen?", items, store.target.ordinal(), i -> {
            store.target = t[i];
            store.save();
            then.run();
        });
    }

    // ---------------------------------------------------------------- Messung

    private void start(boolean again) {
        remeasure = again;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        if (audio.getMode() != AudioManager.MODE_NORMAL) {
            message("Es läuft gerade ein Anruf. Beende ihn und starte die Messung dann.");
            return;
        }
        if (PhoneAudio.isPhoneSpeaker(PhoneAudio.currentOutputType(audio))) {
            new AlertDialog.Builder(this).setTitle("Nicht mit dem Auto verbunden")
                    .setMessage("Der Ton käme aus dem Handylautsprecher, das Ergebnis wäre wertlos. "
                            + "Verbinde das Handy per Bluetooth, Kabel oder Android Auto.")
                    .setPositiveButton("Verbinden", (d, w) -> openBluetooth())
                    .setNegativeButton("Abbrechen", null)
                    .setNeutralButton("Trotzdem messen", (d, w) -> measure()).show();
            return;
        }
        measure();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) { start(remeasure); return; }
        if (r.length == 0) return;
        new AlertDialog.Builder(this).setTitle("Mikrofon nötig")
                .setMessage("Ohne Mikrofon kann die App den Klang nicht messen.")
                .setPositiveButton("Einstellungen", (d, w) -> startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Abbrechen", null).show();
    }

    private void measure() {
        EqProfile eq = store.profile();
        stepsDuringMeasurement = remeasure ? suggestion().steps : new int[eq.freqs.length];
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(PhoneAudio.ATTRIBUTES)
                .setOnAudioFocusChangeListener(change -> {
                    if (change < 0 && screen == Screen.MEASURING) abort("Eine andere App hat die Tonausgabe übernommen.");
                }, main).build();
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            message("Eine andere App belegt gerade die Tonausgabe.");
            return;
        }
        PhoneAudio opened;
        try {
            opened = new PhoneAudio(this);
        } catch (PhoneAudio.AudioException e) {
            audio.abandonAudioFocusRequest(focus);
            message(e.getMessage());
            return;
        }
        io = opened;
        showMeasuring();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int id = ++run;
        MeasurementRunner.Listener ear = new MeasurementRunner.Listener() {
            @Override public void onPhase(MeasurementRunner.Phase p, double x) { post(id, () -> phase(p, x)); }
            @Override public void onLevel(double x, MeasurementRunner.Hint h) { post(id, () -> level(x, h)); }
        };
        new Thread(() -> {
            Measurement m = null;
            String error = null;
            try (PhoneAudio a = opened) {
                m = new MeasurementRunner(a, ear).run();
            } catch (PhoneAudio.Cancelled e) {
                return; // abort() hat die Oberflaeche schon umgestellt
            } catch (MeasurementException e) {
                error = explain(e.reason);
            } catch (PhoneAudio.AudioException e) {
                error = e.getMessage();
            } catch (Exception e) {
                android.util.Log.e("AutoKlang", "Messung fehlgeschlagen", e);
                error = "Unerwarteter Fehler: " + e;
            }
            Measurement result = m;
            String text = error;
            post(id, () -> finish(result, text));
        }, "Messung").start();
    }

    private void post(int id, Runnable r) {
        main.post(() -> { if (id == run && screen == Screen.MEASURING) r.run(); });
    }

    private static String explain(MeasurementException.Reason r) {
        switch (r) {
            case TOO_QUIET: return "Das Testsignal kam nicht laut genug an. Prüfe, ob das Radio auf Bluetooth "
                    + "oder Android Auto steht, und dreh lauter.";
            case CLIPPED: return "Es war zu laut für das Mikrofon. Dreh etwas leiser und miss erneut.";
            case UNSTABLE: return "Der Klang war am Ende anders als am Anfang. Das passiert, wenn das Handy verrutscht, "
                    + "jemand spricht oder ein Klangeffekt im Radio nachregelt. Schalte Surround, Loudness und "
                    + "geschwindigkeitsabhängige Lautstärke aus und miss noch einmal.";
            case SIGNAL_LOST: return "Der Ton hatte zu viele Aussetzer. Schalte WLAN am Handy kurz aus oder nimm ein Kabel "
                    + "und miss noch einmal.";
            default: return "Es war zu laut in der Umgebung. Such einen ruhigeren Platz und miss erneut.";
        }
    }

    private void showMeasuring() {
        LinearLayout l = page(Screen.MEASURING);
        l.setGravity(Gravity.CENTER_VERTICAL);
        phaseText = ui.title(l, "", 26, 0);
        hintText = ui.text(l, "", 18, Ui.MUTED, 8);
        level = bar(l, 28);
        progress = bar(l, 28);
        ui.button(l, "Abbrechen", false, () -> abort(null));
        phase(MeasurementRunner.Phase.AMBIENT, 0);
    }

    private ProgressBar bar(LinearLayout l, int top) {
        ProgressBar b = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        b.setMax(100);
        b.setScaleY(3);
        ui.add(l, b, top);
        return b;
    }

    private void phase(MeasurementRunner.Phase p, double x) {
        progress.setProgress((int) (x * 100), true);
        level.setVisibility(p == MeasurementRunner.Phase.LEVEL ? android.view.View.VISIBLE : android.view.View.INVISIBLE);
        switch (p) {
            case AMBIENT: phaseText.setText("Bitte leise sein"); hintText.setText("Umgebungsgeräusch wird gemessen."); break;
            case LEVEL: phaseText.setText("Lautstärke einstellen"); hintText.setText("Gleich kommt ein Rauschen."); break;
            case BOTH: phaseText.setText("Messung läuft"); hintText.setText("Nichts mehr verstellen und leise sein."); break;
            case LEFT: hintText.setText("Linke Seite. Nichts verstellen und leise sein."); break;
            case RIGHT: hintText.setText("Rechte Seite. Nichts verstellen und leise sein."); break;
            default: hintText.setText("Gleich fertig. Bitte noch kurz leise sein.");
        }
    }

    private void level(double x, MeasurementRunner.Hint h) {
        level.setProgress((int) (x * 100), true);
        switch (h) {
            case LOUDER: hintText.setText("Radio langsam lauter drehen, bis der Balken voll ist."); break;
            case QUIETER: hintText.setText("Zu laut. Etwas leiser drehen."); break;
            default: hintText.setText("Gut so. Nicht mehr verstellen.");
        }
    }

    private void stopAudio() {
        run++;
        if (io != null) io.cancel();
        io = null;
        if (focus != null) audio.abandonAudioFocusRequest(focus);
        focus = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void abort(String why) {
        stopAudio();
        if (remeasure && store.measurement != null) showResult(); else showHome();
        if (why != null) message(why);
    }

    private void finish(Measurement m, String error) {
        if (m == null) { abort(error); return; }
        stopAudio();
        if (remeasure && store.measurement != null)
            store.dbPerStep = EqOptimizer.refineDbPerStep(store.profile(), store.measurement, store.applied,
                    m, stepsDuringMeasurement);
        store.measurement = m;
        store.applied = stepsDuringMeasurement;
        store.save();
        showResult();
    }

    private void message(String s) {
        if (!isFinishing()) new AlertDialog.Builder(this).setMessage(s).setPositiveButton("OK", null).show();
    }

    // ---------------------------------------------------------------- Ergebnis

    private EqOptimizer.Suggestion suggestion() {
        return EqOptimizer.suggest(store.measurement, store.target, store.profile(), store.applied);
    }

    static String[] labels(EqProfile eq) {
        int n = eq.freqs.length;
        if (eq.tone) return n == 2 ? new String[] {"Bass", "Höhen"} : new String[] {"Bass", "Mitten", "Höhen"};
        String[] s = new String[n];
        for (int i = 0; i < n; i++) {
            double f = eq.freqs[i];
            s[i] = f < 1000 ? String.valueOf(Math.round(f))
                    : String.format(Locale.GERMANY, "%.2f", f / 1000).replaceAll(",?0+$", "") + "k";
        }
        return s;
    }

    private void showResult() {
        EqProfile eq = store.profile();
        EqOptimizer.Suggestion s = suggestion();
        String[] names = labels(eq);
        boolean done = Arrays.equals(s.steps, store.applied);
        boolean checked = false;
        for (int v : store.applied) checked |= v != 0;

        LinearLayout l = page(Screen.RESULT);
        ui.title(l, done ? "Passt so" : store.tesla() ? "So stellst du deinen Tesla ein" : "Stell dein Radio so ein", 26, 0);
        ui.text(l, done ? (checked ? "Mehr holt dieser Equalizer nicht heraus. Lass die Regler so stehen."
                : "Der Klang ist schon nah am Ziel. Lass alle Regler auf 0.")
                : store.tesla() ? "Zieh die Regler im Tesla unter Klang auf genau diese Werte."
                : "Übertrag diese Werte in das Klangmenü deines Radios.", 16, Ui.MUTED, 4);

        LinearLayout c = ui.card(l);
        if (store.tesla()) {
            c.setBackground(ui.round(TeslaEqView.CARD, 16));
            ui.add(c, new TeslaEqView(this, s.steps, eq.maxStep), 4);
        } else ui.add(c, new EqView(this, s.steps, names, eq.maxStep), 4);
        for (int i = 0; i < names.length && !store.tesla(); i++) {
            double f = eq.freqs[i];
            String part = f <= 250 ? "Bass" : f < 3000 ? "Mitten" : "Höhen";
            ui.row(c, eq.tone ? names[i] : names[i].replace("k", " k") + (f < 1000 ? " Hz" : "Hz") + "  ·  " + part,
                    Ui.signed(s.steps[i]), null);
        }

        LinearLayout notes = ui.card(l);
        ui.row(notes, "Klang", store.target.label, () -> chooseTarget(this::showResult));
        if (Math.abs(store.measurement.balanceDb) >= 3)
            ui.text(notes, String.format(Locale.GERMANY, "%s ist am Handy %.0f dB lauter. Stell die Balance etwas "
                    + "nach %s, wenn du am Messplatz sitzt.", store.measurement.balanceDb > 0 ? "Links" : "Rechts",
                    Math.abs(store.measurement.balanceDb), store.measurement.balanceDb > 0 ? "rechts" : "links"), 15, Ui.TEXT, 4);
        if (store.measurement.noisy())
            ui.text(notes, "Es war recht laut in der Umgebung. An einem ruhigeren Platz wird das Ergebnis genauer.", 15, Ui.WARN, 4);

        LinearLayout g = ui.card(l);
        ui.title(g, "Klang im Auto", 18, 0);
        ui.text(g, String.format(Locale.GERMANY, done ? "Abweichung vom Ziel: %.1f dB"
                : "Abweichung vom Ziel: %.1f dB, danach etwa %.1f dB", s.errorBefore, s.errorAfter), 15, Ui.MUTED, 4);
        ui.add(g, new CurveView(this, store.measurement, s.predicted, store.target), 8);
        android.text.SpannableStringBuilder key = new android.text.SpannableStringBuilder();
        legend(key, "━ Gemessen   ", Ui.WARN);
        if (!done) legend(key, "━ Nach dem Einstellen   ", Ui.ACCENT);
        legend(key, "╍ Ziel", Ui.MUTED);
        ui.text(g, key, 13, Ui.MUTED, 6);

        if (!done) {
            Button b = ui.button(l, "Eingestellt, jetzt nachmessen", true, () -> start(true));
            b.setId(R.id.again);
            ui.text(l, "Freiwillig: Die App prüft damit das Ergebnis und bessert nach. Stell vorher genau die Werte oben ein.",
                    14, Ui.MUTED, 6);
        }
        ui.button(l, "Neue Messung", false, this::showHome);
    }

    private static void legend(android.text.SpannableStringBuilder b, String s, int color) {
        b.append(s, new android.text.style.ForegroundColorSpan(color), 0);
    }
}
