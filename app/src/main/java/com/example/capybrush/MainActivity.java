package com.example.capybrush;

import android.app.Activity;
import android.media.AudioManager;
import android.os.Bundle;
import android.view.WindowManager;

public class MainActivity extends Activity {
    private ScenePanel panel;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        panel = new ScenePanel(this);
        setContentView(panel);
    }

    @Override
    protected void onPause() {
        super.onPause();
        panel.pauseAll();
    }

    @Override
    protected void onResume() {
        super.onResume();
        panel.resumeAll();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        panel.release();
    }
}
