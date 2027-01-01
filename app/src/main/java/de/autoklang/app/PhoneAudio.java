package de.autoklang.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.os.Build;
import de.autoklang.core.MeasurementRunner;
import de.autoklang.core.TestSignal;
import java.util.ArrayList;
import java.util.List;

/** Spielt das Testsignal ueber das Auto ab und nimmt gleichzeitig mit dem eingebauten Mikrofon auf. */
final class PhoneAudio implements MeasurementRunner.AudioIo, AutoCloseable {
    /** Fehler mit einer Meldung, die der Nutzer direkt versteht. */
    static final class AudioException extends Exception {
        AudioException(String message) { super(message); }
    }

    static final class Cancelled extends Exception {}

    static final AudioAttributes ATTRIBUTES = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    private static final int RATE = TestSignal.RATE;

    private final AudioManager manager;
    private final AudioRecord record;
    private final AudioTrack track;
    private final Thread player;
    private final int outputType;
    private final short[] buffer = new short[4096];
    private volatile MeasurementRunner.Output output = MeasurementRunner.Output.SILENCE;
    private volatile boolean cancelled, closed;
    private boolean heardAnything;
    private int silentSamples;

    PhoneAudio(Context context) throws AudioException {
        manager = context.getSystemService(AudioManager.class);
        record = openMicrophone();
        AudioTrack t = null;
        try {
            t = openTrack();
            track = t;
            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new AudioException("Das Mikrofon wird gerade von einer anderen App benutzt.");
        } catch (AudioException | RuntimeException e) {
            record.release();
            if (t != null) t.release();
            throw e instanceof AudioException ? (AudioException) e
                    : new AudioException("Die Tonausgabe konnte nicht gestartet werden.");
        }
        outputType = currentOutputType(manager);
        player = new Thread(this::playLoop, "Testsignal");
        player.setPriority(Thread.MAX_PRIORITY);
        player.start();
    }

    @SuppressLint("MissingPermission") // MainActivity fragt die Berechtigung vor dem Start ab
    private AudioRecord openMicrophone() throws AudioException {
        List<Integer> sources = new ArrayList<>();
        if ("true".equals(manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)))
            sources.add(MediaRecorder.AudioSource.UNPROCESSED);
        sources.add(MediaRecorder.AudioSource.VOICE_RECOGNITION); // laut Android-Vorgabe ohne Rauschfilter
        sources.add(MediaRecorder.AudioSource.MIC);
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        for (int source : sources) {
            AudioRecord r = null;
            try {
                r = new AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(min, RATE * 2 * 3)); // 3 s Reserve fuer Rechenpausen
            } catch (IllegalArgumentException ignored) { /* naechste Quelle */ }
            if (r == null) continue;
            if (r.getState() != AudioRecord.STATE_INITIALIZED) { r.release(); continue; }
            for (AudioDeviceInfo d : manager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                // Nicht das Freisprechmikrofon des Autos verwenden
                if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) { r.setPreferredDevice(d); break; }
            }
            disableEffects(r.getAudioSessionId());
            return r;
        }
        throw new AudioException("Das Mikrofon lässt sich nicht öffnen. Schließe andere Apps, die es benutzen.");
    }

    private static void disableEffects(int session) {
        try {
            if (NoiseSuppressor.isAvailable()) off(NoiseSuppressor.create(session));
            if (AutomaticGainControl.isAvailable()) off(AutomaticGainControl.create(session));
            if (AcousticEchoCanceler.isAvailable()) off(AcousticEchoCanceler.create(session));
        } catch (RuntimeException ignored) { /* MeasurementRunner erkennt aktive Filter selbst */ }
    }

    private static void off(android.media.audiofx.AudioEffect effect) {
        if (effect != null) effect.setEnabled(false);
    }

    private static AudioTrack openTrack() {
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        return new AudioTrack.Builder()
                .setAudioAttributes(ATTRIBUTES)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(Math.max(min * 2, RATE * 4 / 2)) // mind. 500 ms gegen Aussetzer
                .build();
    }

    private void playLoop() {
        float[] pink = TestSignal.pinkPeriod();
        byte[] block = new byte[4 * 1024]; // 16 Bit stereo, Little Endian
        int pos = 0;
        // Erst fuellen, dann starten: sonst beginnt die Wiedergabe mit einem Aussetzer
        int prefill = track.getBufferSizeInFrames() * 4 / block.length;
        boolean playing = false;
        float left = 0, right = 0, start = 0;
        while (!closed) {
            MeasurementRunner.Output o = output;
            boolean l = o == MeasurementRunner.Output.BOTH || o == MeasurementRunner.Output.LEFT;
            boolean r = o == MeasurementRunner.Output.BOTH || o == MeasurementRunner.Output.RIGHT;
            for (int i = 0; i < block.length; i += 4) {
                // Kanaele weich umschalten; beim allerersten Einsatz 1,5 s einblenden, damit niemand erschrickt
                left += (l ? 1 : 0) > left ? Math.min(1f / 2400, 1 - left) : -Math.min(1f / 2400, left - (l ? 1 : 0));
                right += (r ? 1 : 0) > right ? Math.min(1f / 2400, 1 - right) : -Math.min(1f / 2400, right - (r ? 1 : 0));
                if (l || r) start = Math.min(1, start + 1f / (RATE * 1.5f));
                float s = pink[pos] * start * 32767;
                pos = pos + 1 == pink.length ? 0 : pos + 1;
                int a = (int) (s * left), b = (int) (s * right);
                block[i] = (byte) a;
                block[i + 1] = (byte) (a >> 8);
                block[i + 2] = (byte) b;
                block[i + 3] = (byte) (b >> 8);
            }
            try {
                if (!playing && prefill-- <= 0) { track.play(); playing = true; }
                if (track.write(block, 0, block.length) < 0) return;
            } catch (IllegalStateException e) {
                return; // gerade beendet
            }
        }
    }

    @Override public void play(MeasurementRunner.Output o) { output = o; }

    @Override public float[] record(int n) throws AudioException, Cancelled {
        float[] out = new float[n];
        for (int done = 0; done < n; ) {
            if (cancelled) throw new Cancelled();
            int got = record.read(buffer, 0, Math.min(buffer.length, n - done));
            if (cancelled) throw new Cancelled();
            if (got <= 0) throw new AudioException("Das Mikrofon wurde unterbrochen. Bitte erneut messen.");
            for (int i = 0; i < got; i++) {
                out[done + i] = buffer[i] / 32768f;
                if (buffer[i] != 0) heardAnything = true;
            }
            done += got;
            if (!heardAnything && (silentSamples += got) > 2 * RATE)
                throw new AudioException("Das Mikrofon liefert keinen Ton. Prüfe, ob der Mikrofonzugriff "
                        + "in den Schnelleinstellungen gesperrt ist.");
        }
        if (currentOutputType(manager) != outputType)
            throw new AudioException("Die Verbindung zum Auto hat sich während der Messung geändert. Bitte erneut messen.");
        AudioDeviceInfo mic = record.getRoutedDevice();
        if (mic != null && (mic.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || mic.getType() == AudioDeviceInfo.TYPE_WIRED_HEADSET || mic.getType() == AudioDeviceInfo.TYPE_USB_HEADSET))
            throw new AudioException("Es wird nicht das Handymikrofon benutzt. Trenne angeschlossene Headsets.");
        return out;
    }

    /** Aus jedem Thread aufrufbar; beendet auch einen haengenden Lesevorgang. */
    void cancel() {
        cancelled = true;
        output = MeasurementRunner.Output.SILENCE;
        try { track.pause(); } catch (IllegalStateException ignored) { }
        try { record.stop(); } catch (IllegalStateException ignored) { }
    }

    @Override public void close() {
        closed = true;
        try { track.pause(); track.flush(); } catch (IllegalStateException ignored) { }
        try { player.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        track.release();
        try { record.stop(); } catch (IllegalStateException ignored) { }
        record.release();
    }

    /** Geraetetyp, ueber den Musik gerade laeuft. */
    static int currentOutputType(AudioManager m) {
        AudioDeviceInfo d = currentOutput(m);
        return d == null ? AudioDeviceInfo.TYPE_BUILTIN_SPEAKER : d.getType();
    }

    static AudioDeviceInfo currentOutput(AudioManager m) {
        AudioDeviceInfo[] all = m.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        if (Build.VERSION.SDK_INT >= 33) {
            for (AudioDeviceInfo d : m.getAudioDevicesForAttributes(ATTRIBUTES)) return d;
        }
        int[] order = {AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_AUX_LINE, AudioDeviceInfo.TYPE_LINE_ANALOG};
        for (int type : order) for (AudioDeviceInfo d : all) if (d.getType() == type) return d;
        return null;
    }

    static boolean isPhoneSpeaker(int type) {
        return type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                || Build.VERSION.SDK_INT >= 30 && type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE;
    }
}
