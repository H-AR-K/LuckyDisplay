package com.lucky.display;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.view.WindowManager;
import android.widget.VideoView;
import android.media.MediaPlayer;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {
    // Laptop and tablet must be on the same Wi-Fi network.
    private static final String SERVER = "http://10.169.11.221:8000/";
    private static final long POLL_INTERVAL = 2000L;

    private VideoView video;
    private final Handler handler = new Handler();
    private volatile String currentState = "";
    private volatile boolean activityVisible = true;

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            new Thread(new Runnable() {
                @Override public void run() {
                    String state = readState();
                    if (state != null) {
                        state = state.trim().toLowerCase();
                        if (state.matches("[a-z0-9_-]+")) {
                            File localVideo = downloadVideo(state + ".mp4");
                            if (localVideo != null && activityVisible &&
                                    !state.equals(currentState)) {
                                final String readyState = state;
                                final String path = localVideo.getAbsolutePath();
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        if (!readyState.equals(currentState)) {
                                            currentState = readyState;
                                            playLocalVideo(path);
                                        }
                                    }
                                });
                            }
                        }
                    }
                    if (activityVisible) {
                        handler.postDelayed(poller, POLL_INTERVAL);
                    }
                }
            }, "Lucky-Connection").start();
        }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();

        video = new VideoView(this);
        video.setBackgroundColor(0xFF000000);
        setContentView(video);

        // Connect automatically as soon as the app opens.
        handler.post(poller);
    }

    private void hideSystemUi() {
        getWindow().setFlags(1024, 1024);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_LOW_PROFILE
        );
    }

    private String readState() {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(SERVER + "state.txt?ts=" + System.currentTimeMillis());
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(4000);
            connection.setUseCaches(false);
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(connection.getInputStream(), "UTF-8"));
            String state = reader.readLine();
            reader.close();
            return state;
        } catch (Exception e) {
            android.util.Log.e("LuckyDisplay", "Cannot read state.txt", e);
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    // Download the complete MP4 first. This avoids HTTP range/streaming
    // problems that can occur with VideoView on older Android 4.2 devices.
    private File downloadVideo(String filename) {
        File target = new File(getCacheDir(), filename);
        if (target.exists() && target.length() > 0) return target;

        HttpURLConnection connection = null;
        File temporary = new File(getCacheDir(), filename + ".part");
        try {
            URL url = new URL(SERVER + filename);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(15000);
            connection.setUseCaches(false);
            connection.connect();

            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new Exception("HTTP " + connection.getResponseCode());
            }

            BufferedInputStream input = new BufferedInputStream(connection.getInputStream());
            FileOutputStream output = new FileOutputStream(temporary);
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            output.flush();
            output.close();
            input.close();

            if (temporary.length() == 0) {
                temporary.delete();
                return null;
            }
            if (target.exists()) target.delete();
            if (!temporary.renameTo(target)) {
                temporary.delete();
                return null;
            }
            return target;
        } catch (Exception e) {
            android.util.Log.e("LuckyDisplay", "Cannot download " + filename, e);
            temporary.delete();
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void playLocalVideo(String path) {
        video.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override public void onPrepared(MediaPlayer player) {
                player.setLooping(true);
                video.start();
            }
        });
        video.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override public boolean onError(MediaPlayer player, int what, int extra) {
                android.util.Log.e("LuckyDisplay",
                    "Video playback error: " + what + ", " + extra);
                currentState = "";
                return true; // The poller will retry automatically.
            }
        });
        video.setVideoPath(path);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override protected void onDestroy() {
        activityVisible = false;
        handler.removeCallbacks(poller);
        if (video != null) video.stopPlayback();
        super.onDestroy();
    }
}