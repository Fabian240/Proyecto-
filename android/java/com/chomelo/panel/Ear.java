package com.chomelo.panel;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

/**
 * Escucha qué tan duro suena el cuarto mientras su pantalla está abierta. Solo salen números: el nivel
 * y doce tonos. El sonido se olvida en cada vuelta; no se graba ni se envía.
 */
final class Ear {
    interface Listener {
        /** level: 0 a 100, aproximado. tones: doce valores de 0 a 100, de grave a agudo. */
        void heard(int level, int[] tones);
    }

    static final int RATE = 16000;
    static final int SIZE = 800; // veinte veces por segundo
    static final int[] TONES = {60, 90, 135, 200, 300, 450, 670, 1000, 1500, 2300, 3500, 5200};

    private volatile boolean on;

    @SuppressLint("MissingPermission")
    synchronized void start(Listener listener) throws Ssh.Failure {
        if (on) return;
        int size = Math.max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), SIZE * 4);
        AudioRecord record;
        try {
            record = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, size);
        } catch (IllegalArgumentException | SecurityException e) {
            throw new Ssh.Failure("mic", "Este teléfono no me dejó usar el micrófono");
        }
        if (record.getState() != AudioRecord.STATE_INITIALIZED) {
            record.release();
            throw new Ssh.Failure("mic", "Otra app está usando el micrófono");
        }
        on = true;
        new Thread(() -> {
            short[] wave = new short[SIZE];
            try {
                record.startRecording();
                while (on) {
                    int n = 0;
                    while (on && n < SIZE) {
                        int got = record.read(wave, n, SIZE - n);
                        if (got <= 0) return;
                        n += got;
                    }
                    if (on) listener.heard(level(wave), tones(wave));
                }
            } catch (IllegalStateException e) {
                // otra app tomó el micrófono
            } finally {
                on = false;
                record.release();
            }
        }).start();
    }

    void stop() {
        on = false;
    }

    /** Volumen medio, en decibeles corridos para que un cuarto callado dé cerca de 25. */
    static int level(short[] wave) {
        double sum = 0;
        for (short s : wave) sum += (double) s * s;
        double db = 20 * Math.log10(Math.sqrt(sum / wave.length) / 32768 + 1e-6) + 90;
        return (int) Math.max(0, Math.min(100, Math.round(db)));
    }

    /** Fuerza de cada tono (Goertzel): alcanza para mover unas luces y gasta muy poco. */
    static int[] tones(short[] wave) {
        int[] out = new int[TONES.length];
        for (int i = 0; i < TONES.length; i++) {
            double k = 2 * Math.cos(2 * Math.PI * TONES[i] / RATE);
            double a = 0;
            double b = 0;
            for (short s : wave) {
                double c = s / 32768.0 + k * a - b;
                b = a;
                a = c;
            }
            double power = Math.sqrt(Math.max(0, a * a + b * b - k * a * b)) * 2 / wave.length;
            out[i] = (int) Math.max(0, Math.min(100, Math.round(20 * Math.log10(power + 1e-6) + 90)));
        }
        return out;
    }
}
