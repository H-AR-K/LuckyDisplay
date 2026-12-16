package com.lucky.display;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.view.View;
import android.view.WindowManager;
import android.widget.VideoView;
import android.net.Uri;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.BufferedReader;
import java.io.InputStreamReader;

public class MainActivity extends Activity {
    // Laptop address from the current Wi-Fi test. Change if the laptop IP changes.
    private static final String SERVER = "http://10.169.11.221:8000/";
    private VideoView video;
    private Handler handler = new Handler();
    private String currentState = "";
    private PowerManager.WakeLock wakeLock;

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            new Thread(new Runnable() {
                @Override public void run() {
                    String state = readState();
                    if (state != null && state.length() > 0) {
                        final String newState = state.trim().toUpperCase();
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (!newState.equals(currentState)) {
                                    currentState = newState;
                                    playState(newState);
                                }
                            }
                        });
                    }
                    handler.postDelayed(poller, 2000);
                }
            }).start();
        }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LuckyDisplay:WakeLock");
        wakeLock.acquire();

        video = new VideoView(this);
        video.setBackgroundColor(0xFF000000);
        setContentView(video);
        playState("IDLE");
        handler.post(poller);
    }

    private void hideSystemUi() {
        getWindow().setFlags(1024, 1024); // FLAG_FULLSCREEN
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_LOW_PROFILE
        );
    }

    private String readState() {
        HttpURLConnection c = null;
        try {
            URL url = new URL(SERVER + "state.txt?ts=" + System.currentTimeMillis());
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(1500);
            c.setReadTimeout(1500);
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()));
            String s = r.readLine();
            r.close();
            return s;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void playState(String state) {
        String filename = state.toLowerCase() + ".mp4";
        Uri uri = Uri.parse(SERVER + filename);
        video.setVideoURI(uri);
        video.setOnPreparedListener(mp -> {
            mp.setLooping(true);
            video.start();
        });
        video.setOnErrorListener((mp, what, extra) -> {
            if (!"IDLE".equals(currentState)) {
                currentState = "IDLE";
                playState("IDLE");
            }
            return true;
        });
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(poller);
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }
}
