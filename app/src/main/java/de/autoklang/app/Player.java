package de.autoklang.app;

import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Process;
import de.autoklang.core.TeslaEq;

/** Spielt eine fertig berechnete Stereo-Schleife und blendet weich auf eine andere um, ohne neu anzufangen. */
final class Player implements AutoCloseable {
    private static final int FADE = TeslaEq.RATE / 25; // 40 ms

    private final AudioTrack track;
    private final Thread thread;
    private volatile float[] wanted;
    private volatile boolean closed;

    Player() {
        int min = AudioTrack.getMinBufferSize(TeslaEq.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        track = new AudioTrack.Builder()
                .setAudioAttributes(Output.ATTRIBUTES)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(TeslaEq.RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(Math.max(min * 2, TeslaEq.RATE * 4 / 5)) // mind. 200 ms: sicher, aber noch flott beim Umschalten
                .build();
        thread = new Thread(this::loop, "Musik");
        thread.start();
    }

    /** Alle Schleifen muessen gleich lang sein, dann laeuft die Musik beim Umschalten einfach weiter. */
    void play(float[] stereo) { wanted = stereo; }

    private void loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        byte[] block = new byte[4 * 1024];
        float[] now = null, next = null; // null = Stille
        int pos = 0, fade = 0;
        int prefill = track.getBufferSizeInFrames() * 4 / block.length;
        boolean playing = false;
        while (!closed) {
            for (int i = 0; i < block.length; i += 4) {
                if (fade == 0 && now != wanted) { next = wanted; fade = 1; }
                float w = fade / (float) FADE;
                for (int c = 0; c < 2; c++) {
                    float x = now == null ? 0 : now[pos + c] * (1 - w);
                    if (fade > 0 && next != null) x += next[pos + c] * w;
                    int v = Math.round(x * 32767);
                    block[i + 2 * c] = (byte) v;
                    block[i + 2 * c + 1] = (byte) (v >> 8);
                }
                if (fade > 0 && ++fade > FADE) { now = next; fade = 0; }
                float[] any = now != null ? now : next;
                if (any != null) pos = pos + 2 >= any.length ? 0 : pos + 2;
            }
            try {
                // Erst fuellen, dann starten: sonst beginnt die Wiedergabe mit einem Aussetzer
                if (!playing && prefill-- <= 0) { track.play(); playing = true; }
                if (track.write(block, 0, block.length) < 0) return;
            } catch (IllegalStateException e) {
                return; // gerade beendet
            }
        }
    }

    @Override public void close() {
        closed = true;
        try { track.pause(); track.flush(); } catch (IllegalStateException ignored) { }
        try { thread.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        track.release();
    }
}
