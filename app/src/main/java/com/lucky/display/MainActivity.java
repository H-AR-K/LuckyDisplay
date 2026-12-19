package com.lucky.display;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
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
    private static final String SERVER = "http://10.169.11.221:8000/";
    private static final long POLL_INTERVAL = 2000L;

    private VideoView video;
    private TextView statusText;
    private final Handler handler = new Handler();
    private volatile String currentState = "";
    private volatile boolean activityVisible = true;
    private volatile boolean playbackPrepared = false;
    private volatile boolean downloadInProgress = false;

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            new Thread(new Runnable() {
                @Override public void run() {
                    String state = readState();

                    if (state == null) {
                        if (currentState.length() == 0) {
                            showStatus("Cannot read state.txt\nCheck Wi-Fi and server.");
                        }
                    } else {
                        state = state.trim().toLowerCase();

                        if (!state.matches("[a-z0-9_-]+")) {
                            showStatus("Invalid state.txt content: " + state);
                        } else if (!state.equals(currentState) && !downloadInProgress) {
                            final String requestedState = state;
                            downloadInProgress = true;
                            showStatus("State received: " + requestedState +
                                    "\nDownloading video...");
                            File localVideo = downloadVideo(requestedState + ".mp4");

                            if (localVideo != null && activityVisible) {
                                final String readyState = requestedState;
                                final String path = localVideo.getAbsolutePath();
                                showStatus("Video downloaded: " + localVideo.length() +
                                        " bytes\nPreparing playback...");
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        currentState = readyState;
                                        playbackPrepared = false;
                                        playLocalVideo(path);
                                    }
                                });
                            } else {
                                showStatus("ERROR: Could not download " +
                                        requestedState + ".mp4");
                                downloadInProgress = false;
                            }
                        }
                    }

                    if (activityVisible) handler.postDelayed(poller, POLL_INTERVAL);
                }
            }, "Lucky-Connection").start();
        }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();

        FrameLayout root = new FrameLayout(this);
        video = new VideoView(this);
        video.setBackgroundColor(0xFF000000);
        root.addView(video, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        statusText = new TextView(this);
        statusText.setTextColor(0xFFFFFFFF);
        statusText.setTextSize(18);
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(16, 16, 16, 16);
        statusText.setBackgroundColor(0xCC202020);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        root.addView(statusText, statusParams);
        setContentView(root);

        showStatus("LuckyDisplay started\nConnecting to laptop...");
        handler.post(poller);
    }

    private void showStatus(final String message) {
        android.util.Log.i("LuckyDisplay", message);
        if (statusText != null) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    statusText.setVisibility(View.VISIBLE);
                    statusText.setText(message);
                }
            });
        }
    }

    private void hideStatus() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                statusText.setVisibility(View.GONE);
            }
        });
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

    private File downloadVideo(String filename) {
        File target = new File(getCacheDir(), filename);
        // Always download the latest file from the laptop; never reuse an old cached MP4.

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
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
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
        showStatus("Video downloaded.\nStarting Android video decoder...");

        video.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override public void onPrepared(MediaPlayer player) {
                playbackPrepared = true;
                downloadInProgress = false;
                player.setLooping(true);
                video.start();
                showStatus("PLAYER PREPARED AND STARTED\nWaiting for first video frame...");
                android.util.Log.i("LuckyDisplay", "VIDEO PREPARED AND STARTED");
            }
        });

        video.setOnInfoListener(new MediaPlayer.OnInfoListener() {
            @Override public boolean onInfo(MediaPlayer player, int what, int extra) {
                android.util.Log.i("LuckyDisplay",
                        "Video info: what=" + what + ", extra=" + extra);
                if (what == 3) {
                    android.util.Log.i("LuckyDisplay", "FIRST VIDEO FRAME RENDERED - hiding diagnostics");
                    hideStatus();
                }
                return false;
            }
        });

        video.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override public boolean onError(MediaPlayer player, int what, int extra) {
                android.util.Log.e("LuckyDisplay",
                    "Video playback error: " + what + ", " + extra);
                currentState = "";
                playbackPrepared = false;
                downloadInProgress = false;
                showStatus("VIDEO PLAYBACK FAILED\nError: " + what +
                        "\nExtra: " + extra +
                        "\nThe tablet could not decode this MP4.");
                return true;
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