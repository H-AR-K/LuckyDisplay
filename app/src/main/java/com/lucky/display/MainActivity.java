package com.lucky.display;

import android.app.Activity;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.graphics.Matrix;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity implements TextureView.SurfaceTextureListener {
    private static final String TAG = "LuckyDisplay";
    private volatile String serverBaseUrl = null;
    private static final long POLL_INTERVAL = 2000L;

    private TextureView videoTexture;
    private TextView statusText;
    private Surface videoSurface;
    private MediaPlayer mediaPlayer;
    private String pendingVideoPath = null;
    private int videoWidth = 0;
    private int videoHeight = 0;

    private final Handler handler = new Handler();
    private volatile String currentState = "";
    private volatile boolean activityVisible = true;
    private volatile boolean downloadInProgress = false;

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            new Thread(new Runnable() {
                @Override public void run() {
                    if (serverBaseUrl == null) {
                        String discovered = ServerDiscovery.discoverServer(MainActivity.this, 1400);
                        if (discovered != null) {
                            serverBaseUrl = discovered;
                            android.util.Log.i(TAG, "Discovered Lucky server: " + discovered);
                        }
                    }
                    String state = serverBaseUrl == null ? null : readState();

                    if (state == null) {
                        serverBaseUrl = null;
                        if (currentState.length() == 0) {
                            showStatus("Searching for Lucky laptop...");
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
                                android.util.Log.i(TAG, "Downloaded video: " + path +
                                        " (" + localVideo.length() + " bytes)");
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        currentState = readyState;
                                        playLocalVideo(path);
                                    }
                                });
                            } else {
                                showStatus("DOWNLOAD FAILED: " + requestedState +
                                        ".mp4\nCheck server file and connection.");
                                downloadInProgress = false;
                                serverBaseUrl = null;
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

        videoTexture = new TextureView(this);
        videoTexture.setOpaque(true);
        videoTexture.setBackgroundColor(0xFF000000);
        videoTexture.setSurfaceTextureListener(this);
        root.addView(videoTexture, new FrameLayout.LayoutParams(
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
        android.util.Log.i(TAG, message);
        if (statusText != null) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    statusText.setVisibility(View.GONE);
                    statusText.setText(message);
                }
            });
        }
    }

    private void hideStatus() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (statusText != null) statusText.setVisibility(View.GONE);
            }
        });
    }

    private void hideSystemUi() {
        getWindow().setFlags(1024, 1024);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_LOW_PROFILE);
    }

    private String readState() {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(serverBaseUrl + "state.txt?ts=" + System.currentTimeMillis());
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setUseCaches(false);
            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                String message = "HTTP ERROR " + responseCode + " while reading state.txt";
                android.util.Log.e(TAG, message);
                showStatus(message + "\\nServer: " + serverBaseUrl);
                return null;
            }
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), "UTF-8"));
            String state = reader.readLine();
            reader.close();
            if (state == null || state.trim().length() == 0) {
                showStatus("EMPTY state.txt\\nServer: " + serverBaseUrl);
            }
            return state;
        } catch (Exception e) {
            String detail = e.getClass().getSimpleName() + ": " + e.getMessage();
            android.util.Log.e(TAG, "Cannot read state.txt: " + detail, e);
            showStatus("CONNECTION FAILED\\n" + detail + "\\nServer: " + serverBaseUrl);
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private File downloadVideo(String filename) {
        File target = new File(getCacheDir(), filename);
        File temporary = new File(getCacheDir(), filename + ".part");
        HttpURLConnection connection = null;

        try {
            URL url = new URL(serverBaseUrl + filename + "?ts=" + System.currentTimeMillis());
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Cache-Control", "no-cache");
            connection.connect();

            int response = connection.getResponseCode();
            if (response != HttpURLConnection.HTTP_OK) {
                throw new Exception("HTTP " + response);
            }

            int expectedLength = connection.getContentLength();
            BufferedInputStream input = new BufferedInputStream(connection.getInputStream());
            FileOutputStream output = new FileOutputStream(temporary);
            byte[] buffer = new byte[8192];
            int count;
            long total = 0;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                total += count;
            }
            output.flush();
            output.close();
            input.close();

            if (total < 1024) {
                throw new Exception("Downloaded file is too small: " + total + " bytes");
            }
            if (expectedLength > 0 && total != expectedLength) {
                throw new Exception("Incomplete download: " + total + "/" + expectedLength);
            }

            if (target.exists() && !target.delete()) {
                throw new Exception("Cannot replace old cached file");
            }
            if (!temporary.renameTo(target)) {
                throw new Exception("Cannot finalize downloaded video");
            }
            return target;
        } catch (Exception e) {
            android.util.Log.e(TAG, "Cannot download " + filename, e);
            temporary.delete();
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void playLocalVideo(String path) {
        pendingVideoPath = path;
        downloadInProgress = true;

        if (videoSurface == null || !videoTexture.isAvailable()) {
            showStatus("Video downloaded.\nWaiting for display surface...");
            return;
        }
        startMediaPlayer(path);
    }

    private void startMediaPlayer(String path) {
        releaseMediaPlayer();
        showStatus("Opening video with Android decoder...");

        try {
            final MediaPlayer player = new MediaPlayer();
            mediaPlayer = player;

            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer mp) {
                    try {
                        mp.setLooping(!isOneShotState(currentState));
                        mp.setScreenOnWhilePlaying(true);
                        mp.start();
                        downloadInProgress = false;
                        android.util.Log.i(TAG, "PLAYER STARTED; duration=" +
                                mp.getDuration() + "ms");
                        showStatus("Decoder started. Waiting for visible video frame...");
                    } catch (Exception e) {
                        playbackFailed("START FAILED: " + e.getMessage());
                    }
                }
            });

            player.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override public void onVideoSizeChanged(MediaPlayer mp, int width, int height) {
                    videoWidth = width;
                    videoHeight = height;
                    android.util.Log.i(TAG, "VIDEO SIZE: " + width + "x" + height);
                    applyVideoTransform();
                }
            });

            player.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                @Override public boolean onInfo(MediaPlayer mp, int what, int extra) {
                    android.util.Log.i(TAG, "MEDIA INFO: what=" + what + ", extra=" + extra);
                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        android.util.Log.i(TAG, "VIDEO RENDERING STARTED");
                        hideStatus();
                    }
                    return false;
                }
            });

            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer mp, int what, int extra) {
                    playbackFailed("DECODER ERROR: what=" + what + ", extra=" + extra);
                    return true;
                }
            });

            player.setDataSource(path);
            player.setSurface(videoSurface);
            player.setLooping(!isOneShotState(currentState));
            player.prepareAsync();
        } catch (Exception e) {
            playbackFailed("PLAYER SETUP FAILED: " + e.getMessage());
        }
    }

    // Scale the video and place the visible character in the lower-center area.
    private void applyVideoTransform() {
        if (videoTexture == null || videoWidth <= 0 || videoHeight <= 0) return;

        int viewWidth = videoTexture.getWidth();
        int viewHeight = videoTexture.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0) return;

        float fitScale = Math.min(
                (float) viewWidth / (float) videoWidth,
                (float) viewHeight / (float) videoHeight);

        // Increase character size while keeping a safety margin from the tablet edges.
        float zoom = 3.35f;
        float scale = fitScale * zoom;

        // Approximate center of Viktor in the source video.
        float subjectX = 0.14f;
        float subjectY = 0.34f;

        // Move Viktor further upward and enlarge him while keeping the display centered.
        float targetX = 0.47f;
        float targetY = 0.36f;

        float dx = targetX * viewWidth - subjectX * videoWidth * scale;
        float dy = targetY * viewHeight - subjectY * videoHeight * scale;

        Matrix transform = new Matrix();
        transform.setValues(new float[] {
                scale, 0f, dx,
                0f, scale, dy,
                0f, 0f, 1f
        });
        videoTexture.setTransform(transform);

        android.util.Log.i(TAG, "VIDEO LOWER-CENTER: source=" + videoWidth + "x" + videoHeight
                + ", view=" + viewWidth + "x" + viewHeight
                + ", zoom=" + zoom + ", target=(" + targetX + "," + targetY + ")"
                + ", offsetX=" + dx + ", offsetY=" + dy);
    }

    // Sitting/sleeping clips play once and hold their final frame.
    private boolean isOneShotState(String state) {
        if (state == null) return false;
        String value = state.toLowerCase();
        return value.equals("sleep") || value.equals("sleeping") ||
                value.equals("sit") || value.equals("sitting") ||
                value.equals("seated");
    }

    private void playbackFailed(String message) {
        android.util.Log.e(TAG, message);
        currentState = "";
        downloadInProgress = false;
        releaseMediaPlayer();
        showStatus("VIDEO PLAYBACK FAILED\n" + message);
    }

    private void releaseMediaPlayer() {
        if (mediaPlayer != null) {
            try { mediaPlayer.reset(); } catch (Exception ignored) {}
            try { mediaPlayer.release(); } catch (Exception ignored) {}
            mediaPlayer = null;
        }
    }

    @Override public void onSurfaceTextureAvailable(
            android.graphics.SurfaceTexture surfaceTexture, int width, int height) {
        android.util.Log.i(TAG, "TEXTURE AVAILABLE: " + width + "x" + height);
        videoSurface = new Surface(surfaceTexture);
        if (pendingVideoPath != null) startMediaPlayer(pendingVideoPath);
    }

    @Override public void onSurfaceTextureSizeChanged(
            android.graphics.SurfaceTexture surfaceTexture, int width, int height) {
        android.util.Log.i(TAG, "TEXTURE SIZE CHANGED: " + width + "x" + height);
        applyVideoTransform();
    }

    @Override public boolean onSurfaceTextureDestroyed(
            android.graphics.SurfaceTexture surfaceTexture) {
        releaseMediaPlayer();
        if (videoSurface != null) {
            videoSurface.release();
            videoSurface = null;
        }
        return true;
    }

    @Override public void onSurfaceTextureUpdated(
            android.graphics.SurfaceTexture surfaceTexture) {
        // A frame has reached the TextureView surface.
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override protected void onDestroy() {
        activityVisible = false;
        handler.removeCallbacks(poller);
        releaseMediaPlayer();
        if (videoSurface != null) {
            videoSurface.release();
            videoSurface = null;
        }
        super.onDestroy();
    }
}