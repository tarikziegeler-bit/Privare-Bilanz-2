package de.autoklang.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.AudioDeviceInfoBuilder;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowAudioRecord;
import org.robolectric.shadows.ShadowAudioTrack;

/** Echte App mit echtem Audiocode; nur Lautsprecher und Mikrofon sind durch ein simuliertes Auto ersetzt. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = {35, 29}, qualifiers = "de-w360dp-h800dp-xhdpi")
public class AppTest {
    /** Was der AudioTrack schreibt, kommt gefiltert am AudioRecord an. */
    private static final class Car {
        final ArrayBlockingQueue<short[]> air = new ArrayBlockingQueue<>(4);
        final Random rnd = new Random(1);
        volatile double volume = 0.4, bass;
        volatile boolean mute, dead;
        double low, fade = 1;
        boolean fadesIn;
        int quiet;
        short[] block;
        int pos;

        void play(byte[] b) {
            short[] s = new short[b.length / 2];
            for (int i = 0; i < s.length; i++) s[i] = (short) (b[2 * i] & 255 | b[2 * i + 1] << 8);
            try { while (!air.offer(s, 50, TimeUnit.MILLISECONDS) && !dead) { } }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }

        synchronized int listen(short[] out, int offset, int size) {
            for (int i = 0; i < size; i++) {
                if (block == null || pos >= block.length) {
                    pos = 0;
                    try { block = air.poll(2, TimeUnit.SECONDS); } catch (InterruptedException e) { return -1; }
                    if (block == null) return -1;
                }
                double x = mute ? 0 : (block[pos] + block[pos + 1]) / 2.0 * volume;
                pos += 2;
                if (fadesIn) {
                    quiet = x == 0 ? quiet + 1 : 0;
                    if (quiet > 40000) fade = 0.4;
                    fade += (1 - fade) / 400000;
                    x *= fade;
                }
                low += (x - low) * 0.02; // Tiefpass bei ca. 150 Hz: droehnender Bass
                x += low * bass + rnd.nextGaussian() * 8;
                out[offset + i] = (short) Math.max(-32768, Math.min(32767, Math.round(x)));
            }
            return size;
        }
    }

    private final Car car = new Car();
    private Context app;
    private ActivityController<MainActivity> controller;
    private MainActivity activity;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO);
        ShadowAudioRecord.setSource(new ShadowAudioRecord.AudioRecordSource() {
            @Override public int readInShortArray(short[] d, int o, int n, boolean blocking) { return car.listen(d, o, n); }
        });
        ShadowAudioTrack.addAudioDataListener((ShadowAudioTrack t, byte[] d, AudioFormat f) -> car.play(d));
    }

    @After public void tearDown() {
        car.dead = true;
        if (controller != null) controller.pause().stop().destroy();
        ShadowAudioTrack.resetTest();
        ShadowAudioRecord.clearSource();
    }

    private void connect(int type) {
        // Robolectric liefert vor Android 13 keinen Geraetenamen, daher dort Kabel statt Bluetooth
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && RuntimeEnvironment.getApiLevel() < 33) type = AudioDeviceInfo.TYPE_USB_DEVICE;
        AudioDeviceInfo d = AudioDeviceInfoBuilder.newBuilder().setType(type).build();
        AudioManager m = app.getSystemService(AudioManager.class);
        shadowOf(m).setOutputDevices(List.of(d));
        if (RuntimeEnvironment.getApiLevel() >= 33) shadowOf(m).setAudioDevicesForAttributes(PhoneAudio.ATTRIBUTES, com.google.common.collect.ImmutableList.of(d));
    }

    /** Anderes Radio als den voreingestellten Tesla waehlen. */
    private void threeBands() {
        Store s = new Store(app);
        s.bands = 3;
        s.equalizerChanged();
    }

    private void launch() {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        activity = controller.get();
        idle();
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    private View root() { return activity.findViewById(android.R.id.content); }

    private static void texts(View v, List<String> out) {
        if (v instanceof TextView) out.add(((TextView) v).getText().toString());
        if (v.getContentDescription() != null) out.add(v.getContentDescription().toString());
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) texts(((ViewGroup) v).getChildAt(i), out);
    }

    private String all() {
        List<String> l = new ArrayList<>();
        texts(root(), l);
        return String.join("\n", l);
    }

    private void tap(String text) { assertTrue("Nicht gefunden: " + text + "\n" + all(), tap(root(), text)); idle(); }

    private static boolean tap(View v, String text) {
        if (v instanceof TextView && ((TextView) v).getText().toString().equals(text)) {
            while (v != null && !v.hasOnClickListeners()) v = v.getParent() instanceof View ? (View) v.getParent() : null;
            return v != null && v.performClick();
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
            if (tap(((ViewGroup) v).getChildAt(i), text)) return true;
        return false;
    }

    private void waitWhileMeasuring() throws Exception {
        long end = System.currentTimeMillis() + 60000;
        do { Thread.sleep(20); idle(); } while (all().contains("Abbrechen") && System.currentTimeMillis() < end);
        assertFalse("Messung haengt", all().contains("Abbrechen"));
    }

    private String dialog() {
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        return d == null || !d.isShowing() ? null : String.valueOf(((TextView) d.findViewById(android.R.id.message)).getText());
    }

    /** Ganze Seite als Bild unter app/build/screens ablegen. */
    private void screenshot(String name) throws Exception {
        ViewGroup scroll = (ViewGroup) ((ViewGroup) root()).getChildAt(0);
        int w = 720;
        scroll.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
        scroll.layout(0, 0, w, 1600);
        View page = scroll.getChildAt(0);
        Bitmap b = Bitmap.createBitmap(w, Math.max(1600, page.getHeight()), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Ui.BG);
        page.draw(c);
        File dir = new File("build/screens");
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + "-" + RuntimeEnvironment.getApiLevel() + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    @Test public void boomyCarGetsLessBassAndRemeasureWorks() throws Exception {
        connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        car.bass = 5;
        threeBands();
        launch();
        screenshot("1-start");
        tap("Messung starten");
        assertTrue(all().contains("Bitte leise sein"));
        screenshot("2-messung");
        waitWhileMeasuring();
        assertNull(dialog());
        String t = all();
        assertTrue(t, t.contains("Stell dein Radio so ein"));
        assertTrue(t, t.contains("Bass −"));
        screenshot("3-ergebnis");

        // App beendet und neu gestartet: Ergebnis ist noch da
        controller.pause().stop().destroy();
        launch();
        assertEquals(t, all());

        // Bass wurde heruntergedreht, nachmessen
        car.bass = 1.2;
        tap("Eingestellt, jetzt nachmessen");
        waitWhileMeasuring();
        assertNull(dialog());
        assertTrue(all(), all().contains("Klang im Auto"));
        screenshot("4-nachmessung");
    }

    @Test public void allEqualizerTypesShowResults() throws Exception {
        connect(AudioDeviceInfo.TYPE_USB_DEVICE);
        car.bass = 3;
        launch();
        tap("Messung starten");
        waitWhileMeasuring();
        Store s = new Store(app);
        de.autoklang.core.Measurement m = s.measurement;
        for (int n : new int[] {2, 5, 7, 10, 13, 0}) {
            s.bands = n;
            s.dbPerStep = 0;
            s.measurement = m;
            s.applied = new int[s.profile().freqs.length];
            s.save();
            controller.pause().stop().destroy();
            launch();
            assertTrue(all().contains("Klang im Auto"));
            screenshot("5-regler" + n);
        }
    }

    @Test public void radioThatFadesInGivesNoFalseAlarm() throws Exception {
        connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        car.bass = 5;
        car.fadesIn = true;
        threeBands();
        launch();
        tap("Messung starten");
        waitWhileMeasuring();
        assertNull(dialog());
        assertTrue(all(), all().contains("Bass −"));
    }

    @Test public void teslaShowsValuesLikeTheCar() throws Exception {
        connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        // Update von 1.1 mit gespeichertem altem Ergebnis landet beim Tesla-Profil
        app.getSharedPreferences("autoklang", Context.MODE_PRIVATE).edit().putString("state",
                "{\"bands\":5,\"maxStep\":9,\"custom\":[100],\"target\":\"BALANCED\",\"dbPerStep\":0}").commit();
        car.bass = 5;
        launch();
        assertTrue(all(), all().contains("Authentisches Klangumfeld"));
        assertFalse(all().contains("Bereich\n"));
        screenshot("6-tesla-start");
        tap("Messung starten");
        waitWhileMeasuring();
        assertNull(dialog());
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("rechts: (-?[\\d.]+), (-?[\\d.]+), (-?[\\d.]+), (-?[\\d.]+), (-?[\\d.]+) dB").matcher(all());
        assertTrue(all(), m.find());
        assertTrue(m.group(), Double.parseDouble(m.group(1)) <= -2);
        for (int i = 1; i <= 5; i++) assertEquals(0, Math.abs(Double.parseDouble(m.group(i))) % 0.5, 1e-9);
        screenshot("7-tesla-ergebnis");
        car.bass = 1.5;
        tap("Eingestellt, jetzt nachmessen");
        waitWhileMeasuring();
        assertNull(dialog());
        assertTrue(all().contains("rechts: "));
    }

    @Test public void silentCarIsExplained() throws Exception {
        connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        car.mute = true;
        launch();
        tap("Messung starten");
        waitWhileMeasuring();
        assertTrue(dialog(), dialog().contains("nicht laut genug"));
        assertTrue(all().contains("Messung starten"));
    }

    @Test public void warnsWithoutCar() {
        connect(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
        launch();
        assertTrue(all().contains("Nicht verbunden"));
        tap("Messung starten");
        assertTrue(dialog().contains("Handylautsprecher"));
        assertTrue(all().contains("Messung starten"));
    }

    @Test public void cancelAndBackgroundStopCleanly() throws Exception {
        connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        launch();
        tap("Messung starten");
        tap("Abbrechen");
        assertTrue(all().contains("Messung starten"));
        tap("Messung starten");
        controller.pause().stop();
        idle();
        assertTrue(all().contains("Messung starten"));
        assertTrue(dialog().contains("Hintergrund"));
        controller.restart().resume();
        tap("Messung starten");
        waitWhileMeasuring();
        assertTrue(all(), all().contains("Klang im Auto"));
    }

    @Test public void brokenStorageDoesNotCrash() {
        app.getSharedPreferences("autoklang", Context.MODE_PRIVATE).edit().putString("state", "{\"version\":2,\"bands\":99}").commit();
        connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        launch();
        assertTrue(all().contains("Tesla"));
    }
}
