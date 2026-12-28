package com.khaled.walkie;

import android.media.AudioAttributes;
import android.media.MediaPlayer;

import java.io.File;

public class Player {

    private static MediaPlayer current;

    public static void stopAll() {
        try {
            if (current != null) {
                current.stop();
                current.release();
            }
        } catch (Exception ignored) {
        }
        current = null;
    }

    public static boolean playing() {
        try {
            return current != null && current.isPlaying();
        } catch (Exception e) {
            return false;
        }
    }

    public static void play(File f, final Runnable onDone) {
        if (f == null || !f.exists()) {
            if (onDone != null) onDone.run();
            return;
        }
        stopAll();
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            mp.setDataSource(f.getAbsolutePath());
            mp.prepare();
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mediaPlayer) {
                    if (onDone != null) onDone.run();
                }
            });
            mp.start();
            current = mp;
        } catch (Exception e) {
            if (onDone != null) onDone.run();
        }
    }
}
