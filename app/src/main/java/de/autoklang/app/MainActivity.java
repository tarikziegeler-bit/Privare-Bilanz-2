package de.autoklang.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import de.autoklang.core.TasteTest;
import de.autoklang.core.TeslaEq;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int SONGS = 3, BYTES = 20 * TeslaEq.RATE * 4;

    private enum Screen { HOME, TEST, RESULT }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private Ui ui;
    private Store store;
    private AudioManager audio;
    private ScrollView scroll;
    private Screen screen = Screen.HOME;
    private TextView outputRow, countText, hintText;
    private ProgressBar progress;
    private Button buttonA, buttonB, better, same;

    // Laufender Hoertest
    private int run; // Rueckmeldungen eines abgebrochenen Tests werden ignoriert
    private TasteTest test;
    private Player player;
    private AudioFocusRequest focus;
    private float[][] variants; // null, solange gerechnet wird
    private boolean bPlays, heardB;

    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (screen == Screen.TEST) abort("Die Verbindung zum Auto wurde getrennt.");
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
        if (store.result != null) showResult(); else showHome();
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
        if (screen == Screen.TEST) abort("Der Hörtest wurde abgebrochen, weil die App in den Hintergrund ging.");
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        work.shutdownNow();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (screen == Screen.TEST) abort(null);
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

    private void sliders(LinearLayout l, double[] db, Runnable changed) {
        LinearLayout c = ui.card(l);
        c.setBackground(ui.round(TeslaEqView.CARD, 16));
        ui.add(c, new TeslaEqView(this, db, changed), 4);
    }

    // ---------------------------------------------------------------- Start

    private void showHome() {
        LinearLayout l = page(Screen.HOME);
        ui.title(l, "AutoKlang", 30, 0);
        ui.text(l, "Du vergleichst im Auto immer zwei Klänge. Daraus findet die App die Einstellung, die dir gefällt.",
                16, Ui.MUTED, 4);

        ui.title(l, "So ist dein Tesla jetzt eingestellt", 18, 20);
        ui.text(l, "Stimmt etwas nicht? Zieh die Punkte auf deine Werte.", 15, Ui.MUTED, 2);
        sliders(l, store.current, store::save);

        LinearLayout prep = ui.card(l);
        ui.title(prep, "Vor dem Hörtest", 18, 0);
        outputRow = ui.row(prep, "Ton läuft über", "", this::openBluetooth);
        showOutput();
        ui.text(prep, "1.  Parken und dich normal hinsetzen.\n"
                + "2.  Im Tesla als Quelle Bluetooth wählen.\n"
                + "3.  Unter Klang alle Regler mit dem Pfeil ↺ auf 0 stellen. Nur für den Test.\n"
                + "4.  „Authentisches Klangumfeld“ so lassen, wie du es sonst hörst.\n"
                + "5.  Klangeffekte am Handy (Dolby, Mi Sound) aus.", 15, Ui.TEXT, 4);

        ui.button(l, "Hörtest starten", true, this::start);
        if (store.result != null) ui.button(l, "Letztes Ergebnis", false, this::showResult);
        ui.text(l, TasteTest.QUESTIONS + " kurze Vergleiche, etwa 3 Minuten. Das Mikrofon wird nicht benutzt.", 14, Ui.MUTED, 12);
        ui.text(l, "Musik: „Let's Go Fishin'“ von Karissa Hobbs (CC BY-NC-SA 4.0, gekürzt), „Dancing Fool“ von "
                + "Loyalty Freak Music und „Back In The 80s“ von HoliznaCC0 (beide CC0).", 12, Ui.MUTED, 12);
    }

    private void showOutput() {
        if (outputRow == null) return;
        AudioDeviceInfo d = Output.current(audio);
        boolean phone = Output.isPhone(d);
        outputRow.setText(phone ? "Nicht verbunden" : d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                ? "Bluetooth: " + d.getProductName() : "Kabel");
        outputRow.setTextColor(phone ? Ui.WARN : Ui.ACCENT);
    }

    private void openBluetooth() {
        try { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
        catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    private void message(String s) {
        if (!isFinishing()) new AlertDialog.Builder(this).setMessage(s).setPositiveButton("OK", null).show();
    }

    // ---------------------------------------------------------------- Hoertest

    private void start() {
        if (audio.getMode() != AudioManager.MODE_NORMAL) {
            message("Es läuft gerade ein Anruf. Beende ihn und starte den Hörtest dann.");
            return;
        }
        if (Output.isPhone(Output.current(audio))) {
            new AlertDialog.Builder(this).setTitle("Nicht mit dem Auto verbunden")
                    .setMessage("Die Musik käme aus dem Handylautsprecher, das Ergebnis würde nicht zum Auto passen. "
                            + "Verbinde das Handy per Bluetooth mit dem Tesla.")
                    .setPositiveButton("Verbinden", (d, w) -> openBluetooth())
                    .setNegativeButton("Abbrechen", null)
                    .setNeutralButton("Trotzdem starten", (d, w) -> begin()).show();
            return;
        }
        begin();
    }

    private void begin() {
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(Output.ATTRIBUTES)
                .setOnAudioFocusChangeListener(change -> {
                    if (change < 0 && screen == Screen.TEST) abort("Eine andere App hat die Tonausgabe übernommen.");
                }, main).build();
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            message("Eine andere App belegt gerade die Tonausgabe.");
            return;
        }
        try {
            player = new Player();
        } catch (RuntimeException e) {
            audio.abandonAudioFocusRequest(focus);
            message("Die Tonausgabe konnte nicht gestartet werden.");
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        test = new TasteTest(store.current, System.nanoTime());
        showTest();
        prepare(null);
    }

    private void showTest() {
        LinearLayout l = page(Screen.TEST);
        l.setGravity(Gravity.CENTER_VERTICAL);
        countText = ui.text(l, "", 15, Ui.MUTED, 0);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(TasteTest.QUESTIONS);
        ui.add(l, progress, 4);
        ui.title(l, "Was klingt besser?", 28, 20);
        hintText = ui.text(l, "", 16, Ui.MUTED, 4);
        LinearLayout ab = new LinearLayout(this);
        ui.add(l, ab, 16);
        buttonA = side(ab, "A", false);
        buttonB = side(ab, "B", true);
        better = ui.button(l, "", true, () -> answer(bPlays ? TasteTest.Answer.B : TasteTest.Answer.A));
        same = ui.button(l, "Kein Unterschied", false, () -> answer(TasteTest.Answer.SAME));
        ui.button(l, "Abbrechen", false, () -> abort(null));
    }

    private Button side(LinearLayout row, String name, boolean b) {
        Button x = ui.button(row, name, false, () -> listen(b));
        x.setTextSize(44);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ui.px(130), 1);
        if (b) p.leftMargin = ui.px(12);
        x.setLayoutParams(p);
        return x;
    }

    /** Wertet die Antwort aus und berechnet die naechsten beiden Klaenge; die Musik laeuft solange weiter. */
    private void prepare(TasteTest.Answer answer) {
        variants = null;
        refresh();
        int id = run;
        TasteTest t = test;
        work.execute(() -> {
            try {
                if (answer != null) t.answer(answer);
                if (t.finished()) {
                    main.post(() -> { if (id == run) finish(t); });
                    return;
                }
                // Jede Frage ein anderes Stueck, damit das Ergebnis nicht nur zu einem passt
                float[][] v = TeslaEq.render(song((t.question() - 1) % SONGS + 1), t.a(), t.b());
                main.post(() -> { if (id == run) { variants = v; heardB = false; listen(false); } });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                android.util.Log.e("AutoKlang", "Hoertest fehlgeschlagen", e);
                main.post(() -> { if (id == run) abort("Unerwarteter Fehler: " + e); });
            }
        });
    }

    private short[] song(int n) throws IOException {
        byte[] b = new byte[BYTES];
        try (DataInputStream in = new DataInputStream(getAssets().open(n + ".pcm"))) { in.readFully(b); }
        short[] s = new short[BYTES / 2];
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
        return s;
    }

    private void listen(boolean b) {
        if (variants == null) return;
        bPlays = b;
        heardB |= b;
        player.play(variants[b ? 1 : 0]);
        refresh();
    }

    private void refresh() {
        boolean ready = variants != null, both = ready && heardB;
        if (ready) {
            countText.setText("Vergleich " + test.question() + " von " + TasteTest.QUESTIONS);
            progress.setProgress(test.question() - 1, true);
            hintText.setText(test.question() > 1 ? "Tippe auf A und B und hör den Unterschied. Die Musik läuft dabei weiter."
                    : "Stell im Auto deine normale Lautstärke ein. Tippe dann auf A und B und hör den Unterschied.");
        } else hintText.setText("Einen Moment …");
        for (Button x : new Button[] {buttonA, buttonB}) {
            boolean on = ready && (x == buttonB) == bPlays;
            x.setBackground(ui.round(on ? Ui.ACCENT : Ui.CARD, 20));
            x.setTextColor(on ? 0xFF06231D : Ui.TEXT);
            x.setSelected(on);
            x.setEnabled(ready);
        }
        better.setText(!ready || both ? (bPlays ? "B" : "A") + " klingt besser" : "Hör dir erst B an");
        for (Button x : new Button[] {better, same}) { x.setEnabled(both); x.setAlpha(both ? 1 : 0.4f); }
    }

    private void answer(TasteTest.Answer a) { if (variants != null && heardB) prepare(a); }

    private void stop() {
        run++;
        if (player != null) player.close();
        player = null;
        variants = null;
        test = null;
        if (focus != null) audio.abandonAudioFocusRequest(focus);
        focus = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void abort(String why) {
        stop();
        showHome();
        if (why != null) message(why);
    }

    private void finish(TasteTest t) {
        stop();
        store.result = t.result();
        store.current = t.result();
        store.save();
        improved = t.improved();
        showResult();
    }

    // ---------------------------------------------------------------- Ergebnis

    private Boolean improved; // null, wenn das Ergebnis aus dem Speicher kommt

    private void showResult() {
        LinearLayout l = page(Screen.RESULT);
        boolean kept = Boolean.FALSE.equals(improved);
        ui.title(l, kept ? "Deine alten Werte bleiben" : "So stellst du deinen Tesla ein", 26, 0);
        ui.text(l, kept ? "Im direkten Vergleich am Ende klang die neue Einstellung für dich nicht besser als deine alte. "
                + "Stell die Regler wieder so ein:"
                : improved != null ? "Diese Werte haben dir am Ende besser gefallen als deine alten. "
                + "Zieh die Regler im Tesla unter Klang genau so:"
                : "Dein letztes Ergebnis. Zieh die Regler im Tesla unter Klang genau so:", 16, Ui.MUTED, 4);
        sliders(l, store.result.clone(), null);
        LinearLayout c = ui.card(l);
        ui.title(c, "Erst leiser drehen", 18, 0);
        ui.text(c, "Die Testmusik ist leiser als Spotify. Dreh im Auto herunter, bevor du wieder auf Spotify wechselst.",
                15, Ui.TEXT, 4);
        ui.button(l, "Neuer Hörtest", false, this::showHome);
    }
}
