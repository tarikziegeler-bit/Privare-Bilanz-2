package de.autoklang.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import de.autoklang.core.TasteTest;
import de.autoklang.core.TeslaEq;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
import org.robolectric.shadows.ShadowAudioTrack;

/** Echte App mit echtem Audiocode; ein simulierter Zuhoerer hoert den AudioTrack ab und antwortet danach. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = {35, 29}, qualifiers = "de-w360dp-h800dp-xhdpi")
public class AppTest {
    private static final int LOOP = 20 * TeslaEq.RATE;

    /** Misst ueber eine ganze Schleife, wie laut die Musik ist und wie viel davon Bass ist. */
    private static final class Ear {
        private int skip, frames;
        private double low, bass, all;
        private int last, jump, peak;

        synchronized void hear(byte[] b) {
            for (int i = 0; i < b.length; i += 4) {
                if (skip > 0) { skip--; continue; }
                if (frames >= LOOP) { notifyAll(); return; }
                int x = (short) (b[i] & 255 | b[i + 1] << 8);
                if (frames > 0) jump = Math.max(jump, Math.abs(x - last));
                last = x;
                peak = Math.max(peak, Math.abs(x));
                low += (x - low) * 0.008; // Tiefpass bei ca. 60 Hz
                bass += low * low;
                all += (double) x * x;
                frames++;
            }
        }

        synchronized double bassShare() throws InterruptedException {
            skip = 8000;
            frames = 0;
            bass = all = low = 0;
            long end = System.currentTimeMillis() + 20000;
            while (frames < LOOP && System.currentTimeMillis() < end) wait(100);
            assertEquals("Musik laeuft nicht", LOOP, frames);
            assertTrue("Stille", peak > 1000);
            assertTrue("Uebersteuert", peak < 32700);
            return bass / all;
        }
    }

    private final Ear ear = new Ear();
    private Context app;
    private ActivityController<MainActivity> controller;
    private MainActivity activity;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        ShadowAudioTrack.addAudioDataListener((ShadowAudioTrack t, byte[] d, AudioFormat f) -> ear.hear(d));
    }

    @After public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
        ShadowAudioTrack.resetTest();
    }

    private void connect(int type) {
        // Robolectric liefert vor Android 13 keinen Geraetenamen, daher dort Kabel statt Bluetooth
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && RuntimeEnvironment.getApiLevel() < 33) type = AudioDeviceInfo.TYPE_USB_DEVICE;
        AudioDeviceInfo d = AudioDeviceInfoBuilder.newBuilder().setType(type).build();
        AudioManager m = app.getSystemService(AudioManager.class);
        shadowOf(m).setOutputDevices(List.of(d));
        if (RuntimeEnvironment.getApiLevel() >= 33) shadowOf(m).setAudioDevicesForAttributes(Output.ATTRIBUTES, com.google.common.collect.ImmutableList.of(d));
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

    /** Wartet, bis die naechsten beiden Klaenge berechnet sind oder der Test vorbei ist. */
    private void waitReady() throws Exception {
        long end = System.currentTimeMillis() + 30000;
        do { Thread.sleep(10); idle(); } while (all().contains("Einen Moment") && System.currentTimeMillis() < end);
        assertFalse(all().contains("Einen Moment"));
    }

    private static final Pattern VALUES = Pattern.compile("rechts: (\\S+), (\\S+), (\\S+), (\\S+), (\\S+) dB");

    private double[] values() {
        Matcher m = VALUES.matcher(all());
        assertTrue(all(), m.find());
        double[] d = new double[5];
        for (int i = 0; i < 5; i++) d[i] = Double.parseDouble(m.group(i + 1));
        return d;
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

    /** Jemand, der immer die basslastigere Seite nimmt, muss mehr Bass empfohlen bekommen. */
    @Test public void bassLoverGetsMoreBass() throws Exception {
        connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        launch();
        assertArrayEquals(new double[] {-1, 1, 3, 3, -2.5}, values(), 0);
        screenshot("1-start");
        tap("Hörtest starten");
        for (int q = 1; q <= TasteTest.QUESTIONS; q++) {
            waitReady();
            assertTrue(all(), all().contains("Vergleich " + q + " von"));
            double a = ear.bassShare();
            if (q == 1) screenshot("2-vor-b");
            tap("B");
            double b = ear.bassShare();
            if (q == 1) screenshot("3-vergleich");
            if (a > b) tap("A");
            tap((a > b ? "A" : "B") + " klingt besser");
        }
        waitReady();
        assertNull(dialog());
        assertTrue(all(), all().contains("besser gefallen als deine alten"));
        double[] v = values();
        assertTrue(Arrays.toString(v), v[0] >= 1);
        for (double x : v) assertEquals(0, Math.abs(x) % 0.5, 1e-9);
        screenshot("4-ergebnis");
        controller.pause().stop().destroy();
        launch(); // nach Neustart noch da
        assertArrayEquals(v, values(), 0);
        tap("Neuer Hörtest");
        assertArrayEquals(v, values(), 0);
    }

    @Test public void undecidedListenerKeepsOldValues() throws Exception {
        connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        launch();
        tap("Hörtest starten");
        for (int q = 1; q <= TasteTest.QUESTIONS; q++) {
            waitReady();
            tap("B");
            tap("Kein Unterschied");
        }
        waitReady();
        assertTrue(all().contains("Deine alten Werte bleiben"));
        assertArrayEquals(new double[] {-1, 1, 3, 3, -2.5}, values(), 0);
        screenshot("5-alte-werte");
    }

    /** Ohne B gehoert zu haben, zaehlt keine Antwort. */
    @Test public void bothMustBeHeard() throws Exception {
        connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        launch();
        tap("Hörtest starten");
        waitReady();
        tap("Hör dir erst B an");
        tap("Kein Unterschied");
        idle();
        assertTrue(all().contains("Vergleich 1 von"));
        tap("Abbrechen");
        assertTrue(all().contains("Hörtest starten"));
    }

    @Test public void abortInBackgroundStopsMusic() throws Exception {
        connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        launch();
        tap("Hörtest starten"); // noch waehrend der Berechnung weg
        controller.pause().stop();
        idle();
        assertTrue(dialog().contains("Hintergrund"));
        controller.restart().start().resume();
        Thread.sleep(1500);
        idle();
        assertTrue(all().contains("Hörtest starten"));
        for (Thread t : Thread.getAllStackTraces().keySet()) assertNotEquals("Musik", t.getName());
    }

    @Test public void warnsWithoutCar() throws Exception {
        launch();
        assertTrue(all().contains("Nicht verbunden"));
        tap("Hörtest starten");
        assertTrue(dialog().contains("Handylautsprecher"));
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        idle();
        waitReady();
        assertTrue(all().contains("Vergleich 1 von"));
    }

    @Test public void slidersCanBeDragged() throws Exception {
        launch();
        screenshot("1-start");
        TeslaEqView v = find(root());
        float dp = app.getResources().getDisplayMetrics().density, col = (v.getWidth() - 26 * dp) / 5;
        float mid = (52 * dp + v.getHeight() - 44 * dp) / 2, half = (v.getHeight() - 96 * dp) / 2;
        float x = col / 2, y = mid + half / 8; // Bass steht auf -1
        touch(v, MotionEvent.ACTION_DOWN, x, mid - half * 0.9f); // daneben: nichts verstellen
        touch(v, MotionEvent.ACTION_MOVE, x, mid);
        assertEquals(-1, values()[0], 0);
        touch(v, MotionEvent.ACTION_DOWN, x, y);
        touch(v, MotionEvent.ACTION_MOVE, x, mid - half * 2.1f / 8);
        touch(v, MotionEvent.ACTION_UP, x, mid - half * 2.1f / 8);
        assertEquals(2, values()[0], 0);
        assertEquals(2, new Store(app).current[0], 0);
    }

    private static void touch(View v, int action, float x, float y) {
        MotionEvent e = MotionEvent.obtain(0, 0, action, x, y, 0);
        v.dispatchTouchEvent(e);
        e.recycle();
    }

    private static TeslaEqView find(View v) {
        if (v instanceof TeslaEqView) return (TeslaEqView) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            TeslaEqView t = find(((ViewGroup) v).getChildAt(i));
            if (t != null) return t;
        }
        return null;
    }

    @Test public void brokenStorageDoesNotCrash() {
        app.getSharedPreferences("hoertest", Context.MODE_PRIVATE).edit().putString("current", "1 2 x 4 5").putString("result", "1 2 99 4 5").commit();
        app.getSharedPreferences("autoklang", Context.MODE_PRIVATE).edit().putString("state", "{}").commit();
        launch();
        assertArrayEquals(new double[] {-1, 1, 3, 3, -2.5}, values(), 0);
    }
}
