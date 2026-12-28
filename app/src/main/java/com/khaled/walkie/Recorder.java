package com.khaled.walkie;

import android.content.Context;
import android.media.MediaRecorder;

import java.io.File;

public class Recorder {

    private MediaRecorder rec;
    private File file;
    private long startedAt;

    public File file() { return file; }

    public boolean start(Context c) {
        try {
            File dir = new File(c.getFilesDir(), "audio");
            if (!dir.exists()) dir.mkdirs();
            file = new File(dir, "rec-" + System.currentTimeMillis() + ".m4a");
            rec = new MediaRecorder();
            rec.setAudioSource(MediaRecorder.AudioSource.MIC);
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            rec.setAudioSamplingRate(16000);
            rec.setAudioChannels(1);
            rec.setAudioEncodingBitRate(24000);
            rec.setOutputFile(file.getAbsolutePath());
            rec.prepare();
            rec.start();
            startedAt = System.currentTimeMillis();
            return true;
        } catch (Exception e) {
            cancel();
            return false;
        }
    }

    /** Stops and returns the length in seconds (rounded up, min 1). */
    public int stop() {
        int seconds = 1;
        try {
            if (rec != null) {
                rec.stop();
                rec.release();
                rec = null;
            }
            seconds = Math.max(1, (int) Math.ceil((System.currentTimeMillis() - startedAt) / 1000.0));
        } catch (Exception e) {
            cancel();
        }
        return seconds;
    }

    public void cancel() {
        try {
            if (rec != null) {
                rec.reset();
                rec.release();
            }
        } catch (Exception ignored) {
        }
        rec = null;
        if (file != null && file.exists()) file.delete();
        file = null;
    }
}
