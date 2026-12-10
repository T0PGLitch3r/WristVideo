package com.wristvideo.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.ExoPlayerFactory;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.source.MediaSource;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout;
import com.google.android.exoplayer2.ui.PlayerView;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.ExoMediaSourceFactory;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private LinearLayout body;
    private EditText query;
    private SimpleExoPlayer exo;
    private PlayerView playerView;
    private ExoMediaSourceFactory sourceFactory;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private int generation = 0;
    private String last = "";
    private String currentId;

    private int dp(int n) {
        return (int) (n * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        GlobalPreferences.instance(getApplicationContext());
        home();
    }

    // ---------- UI helpers ----------

    private void releasePlayer() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (playerView != null) {
            playerView.setPlayer(null);
            playerView = null;
        }
        if (exo != null) {
            exo.release();
            exo = null;
        }
        if (sourceFactory != null) {
            sourceFactory.release();
            sourceFactory = null;
        }
    }

    private void layout() {
        releasePlayer();
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.setBackgroundColor(Color.BLACK);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(22), dp(30), dp(22), dp(30));
        body.setBackgroundColor(Color.BLACK);
        s.addView(body);
        setContentView(s);
    }

    private TextView text(String v, int size) {
        TextView t = new TextView(this);
        t.setText(v);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        body.addView(t);
        return t;
    }

    private void button(String v, Runnable r) {
        Button b = new Button(this);
        b.setText(v);
        b.setAllCaps(false);
        body.addView(b, new LinearLayout.LayoutParams(-1, -2));
        b.setOnClickListener(x -> r.run());
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    // ---------- Home / search ----------

    private void home() {
        generation++;
        currentId = null;
        layout();
        text("WristVideo", 22);
        text("YouTube on your wrist", 12);
        query = new EditText(this);
        query.setSingleLine(true);
        query.setHint("Search or video link");
        query.setText(last);
        body.addView(query, new LinearLayout.LayoutParams(-1, -2));
        button("Search / open", () -> submit(query.getText().toString()));
        button("Voice search", () -> {
            try {
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                startActivityForResult(i, 7);
            } catch (Exception e) {
                toast("Voice input unavailable");
            }
        });
    }

    @Override
    protected void onActivityResult(int r, int c, Intent d) {
        super.onActivityResult(r, c, d);
        if (r == 7 && c == RESULT_OK && d != null) {
            ArrayList<String> a = d.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (a != null && !a.isEmpty()) submit(a.get(0));
        }
    }

    private String videoId(String s) {
        if (s.matches("[A-Za-z0-9_-]{11}")) return s;
        try {
            Uri u = Uri.parse(s);
            String h = u.getHost();
            if (h == null) return null;
            String id = null;
            if (h.equals("youtu.be")) id = u.getLastPathSegment();
            else if (h.endsWith("youtube.com")) {
                id = u.getQueryParameter("v");
                String p = u.getPath() == null ? "" : u.getPath();
                if (id == null && (p.startsWith("/shorts/") || p.startsWith("/embed/") || p.startsWith("/live/")))
                    id = u.getLastPathSegment();
            }
            return id != null && id.matches("[A-Za-z0-9_-]{11}") ? id : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void submit(String s) {
        s = s.trim();
        if (s.isEmpty()) return;
        last = s;
        String id = videoId(s);
        if (id != null) {
            play(id);
            return;
        }
        final String q = s;
        final int token = ++generation;
        layout();
        text("Searching…", 18);
        button("Back", this::home);
        worker.execute(() -> {
            try {
                List<MediaGroup> groups = YouTubeServiceManager.instance().getContentService().getSearchObserve(q, 0).blockingFirst();
                LinkedHashMap<String, String> results = new LinkedHashMap<>();
                for (MediaGroup group : groups) {
                    if (group == null || group.getMediaItems() == null) continue;
                    for (MediaItem item : group.getMediaItems()) {
                        if (item == null) continue;
                        String v = item.getVideoId();
                        if (v != null && v.matches("[A-Za-z0-9_-]{11}")) results.put(v, item.getTitle());
                    }
                }
                runOnUiThread(() -> {
                    if (token != generation || isFinishing()) return;
                    layout();
                    text("Search results", 19);
                    button("Back", this::home);
                    if (results.isEmpty()) text("No videos found", 14);
                    int count = 0;
                    for (Map.Entry<String, String> e : results.entrySet()) {
                        if (count++ >= 30) break;
                        String v = e.getKey();
                        button(e.getValue() == null ? v : e.getValue(), () -> play(v));
                    }
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    if (token == generation && !isFinishing()) {
                        layout();
                        text("Search unavailable", 16);
                        text(describe(e), 11);
                        button("Retry", () -> submit(q));
                        button("Back", this::home);
                    }
                });
            }
        });
    }

    // ---------- Playback (SmartTube / ExoPlayer pipeline, no WebView) ----------

    private void play(String id) {
        final int token = ++generation;
        currentId = id;
        layout();
        text("Loading video…", 18);
        button("Back", this::home);
        worker.execute(() -> {
            try {
                MediaItemFormatInfo f = YouTubeServiceManager.instance().getMediaItemService().getFormatInfoObserve(id).blockingFirst();
                runOnUiThread(() -> {
                    if (token != generation || isFinishing()) return;
                    startPlayback(id, f);
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    if (token == generation && !isFinishing()) showError(id, "Couldn't get video info", describe(e));
                });
            }
        });
    }

    private void startPlayback(String id, MediaItemFormatInfo f) {
        if (f == null) {
            showError(id, "No video info returned", null);
            return;
        }
        if (f.isUnplayable()) {
            showError(id, "Video unavailable", f.getPlayabilityReason());
            return;
        }

        releasePlayer();
        sourceFactory = new ExoMediaSourceFactory(this);
        MediaSource source;
        String kind;
        try {
            if (f.containsDashFormats()) {
                kind = "DASH";
                source = sourceFactory.fromDashFormatInfo(f);
            } else if (f.containsSabrFormats()) {
                kind = "SABR";
                source = sourceFactory.fromSabrFormatInfo(f);
            } else if (f.isLive() && f.containsDashUrl()) {
                kind = "Live DASH";
                source = sourceFactory.fromDashManifestUrl(f.getDashManifestUrl());
            } else if (f.containsHlsUrl()) {
                kind = "HLS";
                source = sourceFactory.fromHlsPlaylist(f.getHlsManifestUrl());
            } else if (f.containsUrlFormats()) {
                kind = "URL";
                source = sourceFactory.fromUrlList(f.createUrlList());
            } else {
                showError(id, "No playable streams", f.getPlayabilityReason());
                return;
            }
        } catch (Throwable e) {
            showError(id, "Couldn't prepare stream", describe(e));
            return;
        }
        if (source == null) {
            showError(id, "Couldn't prepare " + kind + " stream", null);
            return;
        }

        // Watch-friendly track limits: small screen, limited decoders and battery.
        DefaultTrackSelector selector = new DefaultTrackSelector();
        selector.setParameters(selector.buildUponParameters()
                .setMaxVideoSize(854, 480)
                .setMaxVideoBitrate(1_500_000)
                .setExceedRendererCapabilitiesIfNecessary(true));

        exo = ExoPlayerFactory.newSimpleInstance(this, selector);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        playerView = new PlayerView(this);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setShutterBackgroundColor(Color.BLACK);
        playerView.setControllerShowTimeoutMs(2500);
        playerView.setPlayer(exo);
        root.addView(playerView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView status = new TextView(this);
        status.setText("Buffering " + kind + "…");
        status.setTextColor(Color.WHITE);
        status.setTextSize(12);
        status.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        lp.topMargin = dp(26);
        root.addView(status, lp);
        setContentView(root);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        final String streamKind = kind;
        exo.addListener(new Player.EventListener() {
            @Override
            public void onPlayerStateChanged(boolean playWhenReady, int state) {
                if (state == Player.STATE_READY) status.setVisibility(android.view.View.GONE);
                else if (state == Player.STATE_BUFFERING) {
                    status.setText("Buffering…");
                    status.setVisibility(android.view.View.VISIBLE);
                } else if (state == Player.STATE_ENDED) home();
            }

            @Override
            public void onPlayerError(ExoPlaybackException error) {
                showError(id, "Playback failed (" + streamKind + ")", describe(error));
            }
        });
        exo.setPlayWhenReady(true);
        exo.prepare(source);
    }

    private void showError(String id, String title, String detail) {
        generation++;
        layout();
        text(title, 16);
        if (detail != null && !detail.isEmpty()) text(detail, 11);
        button("Try again", () -> play(id));
        button("Open on phone/browser", () -> external(id));
        button("Back", this::home);
    }

    private static String describe(Throwable e) {
        StringBuilder sb = new StringBuilder();
        Throwable t = e;
        int depth = 0;
        while (t != null && depth++ < 4) {
            if (sb.length() > 0) sb.append("\n← ");
            sb.append(t.getClass().getSimpleName());
            if (t.getMessage() != null) sb.append(": ").append(t.getMessage());
            t = t.getCause();
        }
        String s = sb.toString();
        return s.length() > 400 ? s.substring(0, 400) + "…" : s;
    }

    private void external(String id) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + id)));
        } catch (Exception e) {
            toast("No app on the watch can open YouTube links");
        }
    }

    // ---------- Lifecycle ----------

    @Override
    public void onBackPressed() {
        if (currentId == null && exo == null) super.onBackPressed();
        else home();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (exo != null) exo.setPlayWhenReady(false);
    }

    @Override
    protected void onDestroy() {
        generation++;
        releasePlayer();
        worker.shutdownNow();
        super.onDestroy();
    }
}
