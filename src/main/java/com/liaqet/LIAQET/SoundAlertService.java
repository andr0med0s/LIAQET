package com.liaqet.LIAQET;

import javax.sound.sampled.*;

/**
 * Встроенный синтезатор звуковых оповещений ЛИАКЭТ (серия из 3 повторов для гарантированного привлечения внимания).
 */
public class SoundAlertService {

    public static void playStrongSignalAlert(boolean isBullish) {
        Thread soundThread = new Thread(() -> {
            try {
                // Восходящий аккорд для BUY (587 Гц -> 880 Гц), нисходящий для SELL (880 Гц -> 523 Гц)
                double freq1 = isBullish ? 587.33 : 880.00;
                double freq2 = isBullish ? 880.00 : 523.25;

                // Проигрываем серию из 3 повторов с ритмичной паузой
                for (int repeat = 0; repeat < 3; repeat++) {
                    playTone(freq1, 130, 0.45);
                    Thread.sleep(35);
                    playTone(freq2, 200, 0.50);

                    if (repeat < 2) {
                        Thread.sleep(350); // Пауза между повторами серии
                    }
                }
            } catch (Exception e) {
                java.awt.Toolkit.getDefaultToolkit().beep();
            }
        });
        soundThread.setDaemon(true);
        soundThread.start();
    }

    private static void playTone(double hz, int msecs, double volume) throws LineUnavailableException {
        float sampleRate = 44100;
        byte[] buf = new byte[1];
        AudioFormat af = new AudioFormat(sampleRate, 8, 1, true, false);
        SourceDataLine sdl = AudioSystem.getSourceDataLine(af);
        sdl.open(af);
        sdl.start();

        int totalSamples = (int) ((msecs / 1000.0) * sampleRate);
        for (int i = 0; i < totalSamples; i++) {
            double angle = i / (sampleRate / hz) * 2.0 * Math.PI;
            double envelope = 1.0;
            if (i > totalSamples * 0.7) {
                envelope = (double) (totalSamples - i) / (totalSamples * 0.3);
            }
            buf[0] = (byte) (Math.sin(angle) * 127.0 * volume * envelope);
            sdl.write(buf, 0, 1);
        }
        sdl.drain();
        sdl.stop();
        sdl.close();
    }
}
