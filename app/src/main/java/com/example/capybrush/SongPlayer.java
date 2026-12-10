package com.example.capybrush;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/** Streams a pre-made PCM buffer through AudioTrack (works on API 3+). */
final class SongPlayer {
    private final short[] pcm;
    private AudioTrack track;
    private Thread thread;
    private volatile boolean stopped;
    private volatile boolean paused;

    SongPlayer(short[] pcm) {
        this.pcm = pcm;
    }

    void start() {
        int min = AudioTrack.getMinBufferSize(Songs.SR, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) return;
        final AudioTrack t;
        try {
            t = new AudioTrack(AudioManager.STREAM_MUSIC, Songs.SR, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 2, 16384), AudioTrack.MODE_STREAM);
            if (t.getState() != AudioTrack.STATE_INITIALIZED) {
                t.release();
                return;
            }
            t.play();
        } catch (Exception e) {
            return;
        }
        track = t;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    int pos = 0;
                    while (!stopped && pos < pcm.length) {
                        if (paused) {
                            Thread.sleep(30);
                            continue;
                        }
                        int n = Math.min(4096, pcm.length - pos);
                        int written = t.write(pcm, pos, n);
                        if (written < 0) break;
                        pos += written;
                    }
                    if (!stopped) {
                        t.stop();          // lets the queued audio finish playing
                        Thread.sleep(1000);
                    }
                } catch (Exception ignored) {
                } finally {
                    try {
                        t.pause();
                        t.flush();
                    } catch (Exception ignored) {
                    }
                    try {
                        t.release();
                    } catch (Exception ignored) {
                    }
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    void pause() {
        paused = true;
        try {
            if (track != null) track.pause();
        } catch (Exception ignored) {
        }
    }

    void resume() {
        paused = false;
        try {
            if (track != null) track.play();
        } catch (Exception ignored) {
        }
    }

    void stop() {
        stopped = true;
        if (thread != null) thread.interrupt();
    }
}
