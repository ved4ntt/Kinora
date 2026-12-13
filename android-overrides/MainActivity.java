package app.kinora.player;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.provider.Settings;
import android.view.Display;
import android.view.WindowManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.ui.AspectRatioFrameLayout;
import com.getcapacitor.BridgeActivity;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Kinora video, behind the page. Two engines:
 *  - ExoPlayer (Media3): fast, hardware decoding. Draws on a TextureView (safer than a SurfaceView punched behind a WebView).
 *  - libVLC (optional, loaded by name): takes over by itself when ExoPlayer cannot decode a track (HEVC 10-bit, DTS, TrueHD, odd MKV...)
 *    or when the stream cannot be seeked. The page never has to know which one is playing.
 * Everything is wrapped so a problem inside a player cannot take the app down, and a crash while playing is remembered:
 * the next start turns off the part that was playing (FFmpeg decoder, then VLC, then the native player as a last resort).
 */
@UnstableApi
public class MainActivity extends BridgeActivity {
  private static final String IDLE = "{\"s\":1,\"pw\":false,\"p\":0,\"d\":0,\"b\":0,\"e\":\"\",\"a\":[],\"t\":[]}";
  private long lastBack = 0;
  private WebView web;
  private ExoPlayer player;
  private FrameLayout box;
  private AspectRatioFrameLayout arl;
  private TextureView tv;
  private KEngine vlc;
  private boolean vlcMissing = false;
  private boolean useVlc = false;
  private boolean triedVlc = false;
  private String lastUrl = "", lastHdr = "{}";
  private float lastRate = 1f;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private volatile String stateJson = IDLE;
  private volatile String err = "";
  private boolean retried = false;
  private final ConcurrentHashMap<String, String> probes = new ConcurrentHashMap<>();
  private final ExecutorService pool = Executors.newFixedThreadPool(4);
  private volatile long updId = -1;
  /* in-app update download (see downloadApp): the APK lives in the app's own cache folder, never in Downloads */
  private volatile boolean updRunning = false;
  private volatile String updState = "none";
  private volatile long updGot = 0, updTotal = 0;
  private volatile File updFile = null;
  private String pendingMime = "";
  private int netRetries = 0;
  private int httpTry = 0;
  private StateSink sink = null;
  private boolean sinkLooked = false;

  // ---- device volume / brightness: the player's controls drive the real phone settings and give them back when it closes ----
  private AudioManager am;
  private boolean devActive = false;
  private int origVol = -1;
  private float origBr = -1f;

  // ---- crash guard ----
  private SharedPreferences kp;
  private int crashes = 0;
  private boolean ffOff = false, vlcOff = false, nativeOff = false;

  private void mark(boolean playing) {
    try { if (kp != null) kp.edit().putBoolean("playing", playing).putString("eng", useVlc ? "vlc" : "exo").apply(); } catch (Throwable ignored) {}
  }

  private static String errState(String e) {
    try { return new JSONObject(IDLE).put("e", e).toString(); } catch (Throwable x) { return IDLE; }
  }

  private void fail(String e) { err = e; stateJson = errState(e); }

  @Override
  public void onCreate(Bundle savedInstanceState) {
    try {
      kp = getSharedPreferences("kinora_native", MODE_PRIVATE);
      crashes = kp.getInt("crashes", 0);
      if (kp.getBoolean("playing", false)) {
        crashes++;
        SharedPreferences.Editor ed = kp.edit().putInt("crashes", crashes).putBoolean("playing", false);
        if ("vlc".equals(kp.getString("eng", ""))) ed.putBoolean("vlcoff", true); else ed.putBoolean("ffoff", true);
        if (crashes >= 3) ed.putBoolean("nativeoff", true);
        ed.apply();
      }
      ffOff = kp.getBoolean("ffoff", false);
      vlcOff = kp.getBoolean("vlcoff", false);
      nativeOff = kp.getBoolean("nativeoff", false);
      final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
      Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
        try { kp.edit().putString("last", String.valueOf(e)).commit(); } catch (Throwable ignored) {}
        if (prev != null) prev.uncaughtException(t, e);
      });
    } catch (Throwable ignored) {}

    // The Capacitor plugin is looked up by name: if its file is not in a build, the app still compiles and the page uses the older JavaScript bridge.
    try { registerPlugin((Class) Class.forName("app.kinora.player.KinoraPlayerPlugin")); } catch (Throwable ignored) {}
    super.onCreate(savedInstanceState);
    cleanOldUpdate();
    try { setVolumeControlStream(AudioManager.STREAM_MUSIC); } catch (Throwable ignored) {}
    final WebView w = getBridge().getWebView();
    web = w;
    WebSettings s = w.getSettings();
    s.setCacheMode(WebSettings.LOAD_NO_CACHE);
    w.clearCache(true);
    s.setMediaPlaybackRequiresUserGesture(false);
    s.setBuiltInZoomControls(false);
    s.setSupportZoom(false);
    w.setOverScrollMode(View.OVER_SCROLL_NEVER);
    w.setVerticalScrollBarEnabled(false);
    w.setHorizontalScrollBarEnabled(false);
    w.setLongClickable(false);
    w.setOnLongClickListener(v -> true);
    w.setHapticFeedbackEnabled(false);

    w.addJavascriptInterface(new Object() {
      @JavascriptInterface
      public void orient(final String mode) {
        runOnUiThread(() -> {
          try {
            boolean land = "land".equals(mode);
            setRequestedOrientation(land ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            getWindow().getDecorView().setSystemUiVisibility(land
              ? (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                 | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
              : View.SYSTEM_UI_FLAG_VISIBLE);
          } catch (Throwable ignored) {}
        });
      }
      /** The installed version, read from the package (always the release number, for example 0.3.57). */
      @JavascriptInterface
      public String version() {
        try {
          PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
          return pi.versionName == null ? "" : pi.versionName;
        } catch (Throwable e) { return ""; }
      }
      @JavascriptInterface public boolean nativeOff() { return nativeOff; }
      /** Android 8+: the user must allow this app to install APKs once. The page asks before it offers the install button. */
      @JavascriptInterface public boolean canInstall() { return canInstallApks(); }
      @JavascriptInterface public void allowInstall() { runOnUiThread(() -> openInstallSettings()); }
      @JavascriptInterface public int crashes() { return crashes; }
      @JavascriptInterface public String lastCrash() { try { return kp.getString("last", ""); } catch (Throwable e) { return ""; } }
      @JavascriptInterface public void played() { try { crashes = 0; kp.edit().putInt("crashes", 0).apply(); } catch (Throwable ignored) {} }
      /** Newest release tag, read from GitHub's own redirect (no API, so no rate limit and no browser CORS rules). Result is read with result(id). */
      @JavascriptInterface public void latest(final String id, final String repo) { pool.execute(() -> probes.put(id, doLatest(repo))); }
      @JavascriptInterface public String result(final String id) { String r = probes.get(id); return r == null ? "" : r; }
      /** Downloads the APK in the background (notification with progress). When it finishes the installer opens by itself. */
      @JavascriptInterface
      public boolean download(final String url, final String name) {
        try {
          DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
          try { long old = kp.getLong("updId", -1); if (old >= 0) dm.remove(old); } catch (Throwable ignored) {}
          DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
          r.setTitle("Kinora update");
          r.setDescription(name);
          r.setMimeType("application/vnd.android.package-archive");
          r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
          r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
          updId = dm.enqueue(r);
          try { kp.edit().putLong("updId", updId).putString("updName", name).apply(); } catch (Throwable ignored) {}
          return true;
        } catch (Throwable e) { return false; }
      }
      /** Progress of the update download, so the page can show a progress bar: {"state":"none|running|ok|failed","p":0-100,"bytes":n,"total":n} */
      @JavascriptInterface
      public String dlStatus() {
        try {
          if (updId < 0) return "{\"state\":\"none\"}";
          DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
          android.database.Cursor c = dm.query(new DownloadManager.Query().setFilterById(updId));
          try {
            if (c == null || !c.moveToFirst()) return "{\"state\":\"none\"}";
            int st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            long got = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
            long tot = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
            String s = st == DownloadManager.STATUS_SUCCESSFUL ? "ok" : st == DownloadManager.STATUS_FAILED ? "failed" : "running";
            int p = tot > 0 ? (int) Math.min(100L, got * 100L / tot) : 0;
            return "{\"state\":\"" + s + "\",\"p\":" + p + ",\"bytes\":" + got + ",\"total\":" + tot + "}";
          } finally { if (c != null) c.close(); }
        } catch (Throwable e) { return "{\"state\":\"none\"}"; }
      }
      /** Opens the installer for the downloaded update again (when the first prompt was dismissed). */
      @JavascriptInterface
      public boolean installUpdate() {
        try {
          if (updId < 0) updId = kp.getLong("updId", -1);
          if (updId < 0) return false;
          if (!canInstallApks()) { openInstallSettings(); return false; }
          DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
          Uri u = dm.getUriForDownloadedFile(updId);
          if (u == null) return false;
          Intent i = new Intent(Intent.ACTION_VIEW);
          i.setDataAndType(u, "application/vnd.android.package-archive");
          i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
          startActivity(i);
          return true;
        } catch (Throwable e) { return false; }
      }
      /** In-app update download: the APK is saved in the app's own storage (no copy in Downloads, no system notification); the page shows the progress with dlStatusApp(). The installer opens by itself when it is done. */
      @JavascriptInterface
      public boolean downloadApp(final String url, final String name) {
        try {
          if (updRunning) return true;
          final String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
          updRunning = true; updState = "running"; updGot = 0; updTotal = 0; updFile = null;
          kp.edit().putString("updName", safe).apply();
          pool.execute(() -> doDownloadApp(url, safe));
          return true;
        } catch (Throwable e) { updRunning = false; return false; }
      }
      /** {"state":"none|running|ok|failed","p":0-100,"bytes":n,"total":n} */
      @JavascriptInterface
      public String dlStatusApp() {
        int p = updTotal > 0 ? (int) Math.min(100L, updGot * 100L / updTotal) : 0;
        return "{\"state\":\"" + updState + "\",\"p\":" + p + ",\"bytes\":" + updGot + ",\"total\":" + updTotal + "}";
      }
      /** Opens the installer for the update downloaded by downloadApp(). */
      @JavascriptInterface public boolean installApp() { return openInstaller(); }
    }, "KinoraNative");

    w.addJavascriptInterface(new Object() {
      @JavascriptInterface public void load(final String url, final String headers, final long startMs, final float rate) { runOnUiThread(() -> doLoad(url, headers, startMs, rate, "auto")); }
      /** mode: "auto" (ExoPlayer, VLC when needed), "exo" or "vlc" */
      @JavascriptInterface public void loadx(final String url, final String headers, final long startMs, final float rate, final String mode) { runOnUiThread(() -> doLoad(url, headers, startMs, rate, mode)); }
      @JavascriptInterface public void play() { runOnUiThread(() -> { try { mark(true); if (useVlc && vlc != null) vlc.play(); else if (player != null) player.setPlayWhenReady(true); } catch (Throwable ignored) {} }); }
      @JavascriptInterface public void pause() { runOnUiThread(() -> { try { if (useVlc && vlc != null) vlc.pause(); else if (player != null) player.setPlayWhenReady(false); } catch (Throwable ignored) {} }); }
      @JavascriptInterface public void seek(final long ms) { runOnUiThread(() -> { try { if (useVlc && vlc != null) vlc.seek(ms); else if (player != null) player.seekTo(Math.max(0, ms)); } catch (Throwable ignored) {} }); }
      @JavascriptInterface public void rate(final float r) { runOnUiThread(() -> { try { if (useVlc && vlc != null) vlc.rate(r); else if (player != null && r > 0) player.setPlaybackSpeed(r); } catch (Throwable ignored) {} }); }
      @JavascriptInterface public void volume(final float v) { runOnUiThread(() -> { try { if (useVlc && vlc != null) vlc.volume(v); else if (player != null) player.setVolume(Math.max(0f, Math.min(1f, v))); } catch (Throwable ignored) {} }); }
      @JavascriptInterface public void stop() { runOnUiThread(() -> doStop()); }
      @JavascriptInterface public String state() { return stateJson; }
      @JavascriptInterface public void selectAudio(final int i) { runOnUiThread(() -> { if (useVlc && vlc != null) vlc.selectAudio(i); else pickTrack(C.TRACK_TYPE_AUDIO, i); }); }
      @JavascriptInterface public void selectText(final int i) { runOnUiThread(() -> { if (useVlc && vlc != null) vlc.selectText(i); else pickTrack(C.TRACK_TYPE_TEXT, i); }); }
      @JavascriptInterface public String engine() { return useVlc ? "vlc" : "exo"; }
      @JavascriptInterface public boolean canVlc() { return ensureVlc(); }
      /** Hand the same stream to the other engine from the current position (for example when seeking is not possible in ExoPlayer). */
      @JavascriptInterface public void switchEngine(final String mode) {
        runOnUiThread(() -> {
          try {
            if (lastUrl == null || lastUrl.isEmpty()) return;
            long p = 0;
            try { p = useVlc ? new JSONObject(stateJson).optLong("p", 0) : (player != null ? player.getCurrentPosition() : 0); } catch (Throwable ignored) {}
            if ("vlc".equals(mode)) { triedVlc = true; startVlc(lastUrl, parseHeaders(lastHdr), p, lastRate); }
            else startExo(lastUrl, parseHeaders(lastHdr), p, lastRate);
          } catch (Throwable ignored) {}
        });
      }
      /** Quick reachability check of a stream (first bytes only). Result is read with probeResult(id). */
      @JavascriptInterface public void probe(final String id, final String url, final String headers) { pool.execute(() -> probes.put(id, doProbe(url, headers))); }
      @JavascriptInterface public String probeResult(final String id) { String r = probes.get(id); return r == null ? "" : r; }
    }, "KinoraPlayer");

    // Real phone volume and brightness for the player controls. begin() remembers the levels when the player opens,
    // end() puts them back when it closes. caps() reports what this phone can decode and output (shown in Settings).
    w.addJavascriptInterface(new Object() {
      @JavascriptInterface public void begin() { runOnUiThread(() -> devBegin()); }
      @JavascriptInterface public void end() { runOnUiThread(() -> devEnd()); }
      @JavascriptInterface public float volume() { return devVolume(); }
      @JavascriptInterface public void setVolume(final float v) { runOnUiThread(() -> devSetVolume(v)); }
      @JavascriptInterface public float brightness() { return devBrightness(); }
      @JavascriptInterface public void setBrightness(final float v) { runOnUiThread(() -> devSetBrightness(v)); }
      @JavascriptInterface public String caps() { return buildCaps(); }
    }, "KinoraDevice");

    getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
      @Override
      public void handleOnBackPressed() {
        w.evaluateJavascript("(window.__kBack ? window.__kBack() : 0)", value -> {
          if ("1".equals(value)) return;
          long now = System.currentTimeMillis();
          if (now - lastBack < 2000) {
            finish();
          } else {
            lastBack = now;
            Toast.makeText(MainActivity.this, "Press back again to exit", Toast.LENGTH_SHORT).show();
          }
        });
      }
    });

    try {
      IntentFilter f = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
      if (Build.VERSION.SDK_INT >= 33) registerReceiver(dlDone, f, Context.RECEIVER_EXPORTED); else registerReceiver(dlDone, f);
    } catch (Throwable ignored) {}
  }

  // ---------------------------------------------------------------- Capacitor plugin entry points (KinoraPlayerPlugin) and small helpers
  /** null = accepted, otherwise the reason it was refused. The real work happens on the UI thread like every other player call. */
  String pLoad(final String url, final String headers, final long startMs, final float rate, final String mode, final String mime) {
    if (nativeOff) return "NATIVE_OFF: the native player was switched off after repeated crashes";
    runOnUiThread(() -> { pendingMime = mime == null ? "" : mime; doLoad(url, headers, startMs, rate, mode == null || mode.isEmpty() ? "auto" : mode); });
    return null;
  }
  void pPlay() { runOnUiThread(() -> { try { mark(true); if (useVlc && vlc != null) vlc.play(); else if (player != null) player.setPlayWhenReady(true); } catch (Throwable ignored) {} }); }
  void pPause() { runOnUiThread(() -> { try { if (useVlc && vlc != null) vlc.pause(); else if (player != null) player.setPlayWhenReady(false); } catch (Throwable ignored) {} }); }
  void pSeek(final long ms) { runOnUiThread(() -> { try { if (useVlc && vlc != null) vlc.seek(ms); else if (player != null) player.seekTo(Math.max(0, ms)); } catch (Throwable ignored) {} }); }
  void pRate(final float r) { runOnUiThread(() -> { try { if (useVlc && vlc != null) vlc.rate(r); else if (player != null && r > 0) player.setPlaybackSpeed(r); } catch (Throwable ignored) {} }); }
  void pVolume(final float v) { runOnUiThread(() -> { try { if (useVlc && vlc != null) vlc.volume(v); else if (player != null) player.setVolume(Math.max(0f, Math.min(1f, v))); } catch (Throwable ignored) {} }); }
  void pStop() { runOnUiThread(() -> doStop()); }
  void pAudio(final int i) { runOnUiThread(() -> { if (useVlc && vlc != null) vlc.selectAudio(i); else pickTrack(C.TRACK_TYPE_AUDIO, i); }); }
  void pText(final int i) { runOnUiThread(() -> { if (useVlc && vlc != null) vlc.selectText(i); else pickTrack(C.TRACK_TYPE_TEXT, i); }); }
  String pState() { return stateJson; }
  String pCaps() { return buildCaps(); }
  String pProbe(String url, String headers) { return doProbe(url, headers); }
  void pSwitch(final String mode) {
    runOnUiThread(() -> {
      try {
        if (lastUrl == null || lastUrl.isEmpty()) return;
        long p = 0;
        try { p = useVlc ? new JSONObject(stateJson).optLong("p", 0) : (player != null ? player.getCurrentPosition() : 0); } catch (Throwable ignored) {}
        if ("vlc".equals(mode)) { triedVlc = true; startVlc(lastUrl, parseHeaders(lastHdr), p, lastRate); }
        else startExo(lastUrl, parseHeaders(lastHdr), p, lastRate);
      } catch (Throwable ignored) {}
    });
  }

  /** The player state goes to the page as an event (about four times a second), so the page does not have to poll the bridge. */
  private void pushPlug() {
    try {
      if (!sinkLooked) {
        sinkLooked = true;
        com.getcapacitor.PluginHandle ph = getBridge().getPlugin("KinoraExoPlayer");
        if (ph != null && ph.getInstance() instanceof StateSink) sink = (StateSink) ph.getInstance();
      }
      if (sink != null) sink.pushState(stateJson);
    } catch (Throwable ignored) {}
  }

  /** A sentence a person can act on, not just the error code name. */
  private String humanError(PlaybackException e) {
    try {
      Throwable cz = e.getCause();
      if (cz instanceof HttpDataSource.InvalidResponseCodeException) {
        int rc = ((HttpDataSource.InvalidResponseCodeException) cz).responseCode;
        if (rc == 401 || rc == 403) return "HTTP " + rc + ": the host refused the request (the link may have expired or needs other headers)";
        if (rc == 404 || rc == 410) return "HTTP " + rc + ": the file is gone on the host";
        if (rc == 429) return "HTTP 429: the host is limiting requests, try again in a minute";
        if (rc >= 500) return "HTTP " + rc + ": the host has a problem";
        return "HTTP " + rc + " from the host";
      }
      switch (e.errorCode) {
        case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED: return "IO_NETWORK_CONNECTION_FAILED: could not reach the host";
        case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT: return "IO_NETWORK_CONNECTION_TIMEOUT: the host did not answer in time";
        case PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND: return "IO_FILE_NOT_FOUND: the file is gone on the host";
        case PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED:
        case PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED: return "PARSING_CONTAINER: this link is not a video file this phone can open (the host may have sent a web page)";
        case PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES: return "DECODING_FORMAT_EXCEEDS_CAPABILITIES: this phone cannot decode this resolution or profile";
        case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED: return "DECODING_FORMAT_UNSUPPORTED: this phone cannot decode this video or audio format";
        default: return e.getErrorCodeName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
      }
    } catch (Throwable x) { return String.valueOf(e); }
  }

  /** Links from add-ons sometimes carry spaces, brackets or non-ASCII letters. A browser fixes that silently; the plain HTTP stack sends them as they are and many hosts answer 400. */
  private static String cleanUrl(String u) {
    if (u == null) return "";
    u = u.trim();
    StringBuilder sb = new StringBuilder(u.length() + 8);
    for (int i = 0; i < u.length(); ) {
      int cp = u.codePointAt(i);
      i += Character.charCount(cp);
      if (cp > 127) {
        try {
          for (byte b : new String(Character.toChars(cp)).getBytes("UTF-8")) sb.append(String.format("%%%02X", b & 0xFF));
        } catch (Throwable ex) { sb.appendCodePoint(cp); }
        continue;
      }
      char ch = (char) cp;
      switch (ch) {
        case ' ': sb.append("%20"); break;
        case '|': sb.append("%7C"); break;
        case '[': sb.append("%5B"); break;
        case ']': sb.append("%5D"); break;
        case '{': sb.append("%7B"); break;
        case '}': sb.append("%7D"); break;
        case '^': sb.append("%5E"); break;
        case '`': sb.append("%60"); break;
        case '"': sb.append("%22"); break;
        case '<': sb.append("%3C"); break;
        case '>': sb.append("%3E"); break;
        case '\\': sb.append("%5C"); break;
        default: sb.append(ch);
      }
    }
    return sb.toString();
  }

  private static boolean hasKey(Map<String, String> m, String k) {
    for (String x : m.keySet()) { if (x.equalsIgnoreCase(k)) return true; }
    return false;
  }

  private void doDownloadApp(String url, String name) {
    HttpURLConnection c = null;
    try {
      File dir = new File(getCacheDir(), "updates");
      if (!dir.exists()) dir.mkdirs();
      File[] old = dir.listFiles();
      if (old != null) for (File f : old) f.delete();
      File out = new File(dir, name);
      String cur = url;
      for (int hop = 0; hop < 6; hop++) {
        c = (HttpURLConnection) new URL(cur).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15000);
        c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent", "KinoraApp");
        int code = c.getResponseCode();
        if (code >= 300 && code < 400) {
          String loc = c.getHeaderField("Location");
          c.disconnect();
          c = null;
          if (loc == null) throw new IOException("redirect without a target");
          cur = new URL(new URL(cur), loc).toString();
          continue;
        }
        if (code != 200) throw new IOException("HTTP " + code);
        break;
      }
      if (c == null) throw new IOException("too many redirects");
      updTotal = c.getContentLengthLong();
      try (InputStream in = c.getInputStream(); FileOutputStream fo = new FileOutputStream(out)) {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) { fo.write(buf, 0, n); updGot += n; }
      }
      if (updTotal > 0 && updGot < updTotal) throw new IOException("the download was cut short");
      updFile = out;
      updState = "ok";
      runOnUiThread(() -> openInstaller());
    } catch (Throwable e) {
      updState = "failed";
    } finally {
      updRunning = false;
      try { if (c != null) c.disconnect(); } catch (Throwable ignored) {}
    }
  }

  private boolean openInstaller() {
    try {
      File f = updFile;
      if (f == null || !f.exists()) {
        String nm = kp.getString("updName", "");
        if (!nm.isEmpty()) f = new File(new File(getCacheDir(), "updates"), nm);
      }
      if (f == null || !f.exists()) return false;
      if (!canInstallApks()) { openInstallSettings(); return false; }
      Uri u = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
      Intent i = new Intent(Intent.ACTION_VIEW);
      i.setDataAndType(u, "application/vnd.android.package-archive");
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
      startActivity(i);
      return true;
    } catch (Throwable e) { return false; }
  }

  /** compares dotted versions: negative when a is older than b */
  private static int verCmp(String a, String b) {
    String[] x = a.split("[^0-9]+"), y = b.split("[^0-9]+");
    for (int i = 0; i < Math.max(x.length, y.length); i++) {
      int p = 0, q = 0;
      try { p = i < x.length && !x[i].isEmpty() ? Integer.parseInt(x[i]) : 0; } catch (Throwable ignored) {}
      try { q = i < y.length && !y[i].isEmpty() ? Integer.parseInt(y[i]) : 0; } catch (Throwable ignored) {}
      if (p != q) return p < q ? -1 : 1;
    }
    return 0;
  }

  /** Once the new version is running, its downloaded installer is deleted automatically (from the app's storage, and any copy the older system downloader left in Downloads). */
  private void cleanInAppUpdates() {
    try {
      if (updRunning) return;
      PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
      String cur = pi.versionName == null ? "" : pi.versionName;
      File dir = new File(getCacheDir(), "updates");
      File[] fs = dir.listFiles();
      if (fs != null) for (File f : fs) {
        String v = f.getName().replaceAll("^Kinora-", "").replaceAll("\\.apk$", "");
        if (cur.isEmpty() || verCmp(cur, v) >= 0) f.delete(); /* installed version is the same or newer: the file is no longer needed */
      }
      File[] left = dir.listFiles();
      if (left == null || left.length == 0) kp.edit().remove("updName").apply();
    } catch (Throwable ignored) {}
    try {
      File pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
      PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
      String cur = pi.versionName == null ? "" : pi.versionName;
      File[] fs = pub == null ? null : pub.listFiles((d, n) -> n.startsWith("Kinora-") && n.endsWith(".apk"));
      if (fs != null) for (File f : fs) {
        String v = f.getName().replaceAll("^Kinora-", "").replaceAll("\\.apk$", "");
        if (cur.isEmpty() || verCmp(cur, v) >= 0) f.delete();
      }
    } catch (Throwable ignored) {}
  }

  private boolean canInstallApks() {
    try { return Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls(); } catch (Throwable e) { return true; }
  }

  private void openInstallSettings() {
    try {
      if (Build.VERSION.SDK_INT < 26) return;
      Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      startActivity(i);
    } catch (Throwable ignored) {}
  }

  /** After an update, the downloaded APK is no longer needed: remove it from Downloads. */
  private void cleanOldUpdate() {
    cleanInAppUpdates();
    try {
      long id = kp.getLong("updId", -1);
      String nm = kp.getString("updName", "");
      if (id < 0 || nm.isEmpty()) return;
      PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
      String cur = pi.versionName == null ? "" : pi.versionName;
      if (!cur.isEmpty() && nm.contains(cur)) {
        ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).remove(id);
        kp.edit().remove("updId").remove("updName").apply();
      }
    } catch (Throwable ignored) {}
  }

  // ---------------------------------------------------------------- device volume and brightness
  private AudioManager audio() {
    if (am == null) am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
    return am;
  }

  private void devBegin() {
    try {
      if (devActive) return;
      devActive = true;
      AudioManager a = audio();
      origVol = a != null ? a.getStreamVolume(AudioManager.STREAM_MUSIC) : -1;
      origBr = getWindow().getAttributes().screenBrightness; // -1 means "follow the system setting"
    } catch (Throwable ignored) {}
  }

  private void devEnd() {
    try {
      if (!devActive) return;
      devActive = false;
      WindowManager.LayoutParams lp = getWindow().getAttributes();
      lp.screenBrightness = origBr >= 0f ? origBr : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
      getWindow().setAttributes(lp);
      AudioManager a = audio();
      if (a != null && origVol >= 0) a.setStreamVolume(AudioManager.STREAM_MUSIC, origVol, 0);
    } catch (Throwable ignored) {}
  }

  private float devVolume() {
    try {
      AudioManager a = audio();
      int max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
      return max > 0 ? a.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) max : 0f;
    } catch (Throwable e) { return 0f; }
  }

  private void devSetVolume(float v) {
    try {
      AudioManager a = audio();
      int max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
      a.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(Math.max(0f, Math.min(1f, v)) * max), 0);
    } catch (Throwable ignored) {}
  }

  private float devBrightness() {
    try {
      float b = getWindow().getAttributes().screenBrightness;
      if (b >= 0f) return b;
      return Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS) / 255f;
    } catch (Throwable e) { return 0.5f; }
  }

  private void devSetBrightness(float v) {
    try {
      WindowManager.LayoutParams lp = getWindow().getAttributes();
      lp.screenBrightness = Math.max(0.02f, Math.min(1f, v));
      getWindow().setAttributes(lp);
    } catch (Throwable ignored) {}
  }

  // The levels go back when the app leaves the screen too (the page sets them again when it returns).
  @Override
  public void onStop() {
    try { devEnd(); } catch (Throwable ignored) {}
    super.onStop();
  }

  // ---------------------------------------------------------------- what this phone can really do (read from the system, shown in Settings)
  // This is what the phone reports. Only playing a file proves a format works, so the page treats it as a hint, never a promise.
  private static int dvNumber(int p) {
    if (p == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtr) return 4;
    if (p == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheStn) return 5;
    if (p == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDth) return 6;
    if (p == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtb) return 7;
    if (p == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt) return 8;
    if (p == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvavSe) return 9;
    return 0;
  }

  private JSONObject codecInfo(String mime) {
    JSONObject o = new JSONObject();
    try {
      boolean any = false, hw = false, sw = false, uhd = false, main10 = false, hdr10 = false, hdr10p = false;
      boolean video = mime.startsWith("video/");
      JSONArray dv = new JSONArray();
      MediaCodecInfo[] list = new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos();
      for (MediaCodecInfo ci : list) {
        if (ci.isEncoder()) continue;
        String type = null;
        for (String t : ci.getSupportedTypes()) { if (t.equalsIgnoreCase(mime)) { type = t; break; } }
        if (type == null) continue;
        any = true;
        String n = ci.getName().toLowerCase(Locale.ROOT);
        boolean soft = n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.contains(".sw.");
        boolean hard = Build.VERSION.SDK_INT >= 29 ? (ci.isHardwareAccelerated() && !ci.isSoftwareOnly()) : !soft;
        if (hard) hw = true; else sw = true;
        if (!hard) continue;
        MediaCodecInfo.CodecCapabilities cc = ci.getCapabilitiesForType(type);
        if (video) {
          try {
            MediaCodecInfo.VideoCapabilities vc = cc.getVideoCapabilities();
            if (vc != null && vc.isSizeSupported(3840, 2160)) uhd = true;
          } catch (Throwable ignored) {}
        }
        if (cc.profileLevels != null) {
          for (MediaCodecInfo.CodecProfileLevel pl : cc.profileLevels) {
            if ("video/hevc".equals(mime)) {
              if (pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10) main10 = true;
              if (pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10) hdr10 = true;
              if (pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus) hdr10p = true;
            } else if ("video/dolby-vision".equals(mime)) {
              int num = dvNumber(pl.profile);
              if (num > 0) {
                boolean seen = false;
                for (int i = 0; i < dv.length(); i++) { if (dv.optInt(i) == num) seen = true; }
                if (!seen) dv.put(num);
              }
            }
          }
        }
      }
      o.put("any", any);
      o.put("hw", hw);
      o.put("sw", sw);
      if (video) o.put("uhd", uhd);
      if ("video/hevc".equals(mime)) { o.put("main10", main10); o.put("hdr10", hdr10); o.put("hdr10plus", hdr10p); }
      if ("video/dolby-vision".equals(mime)) o.put("profiles", dv);
    } catch (Throwable ignored) {}
    return o;
  }

  /** The FFmpeg audio extension (software AC-3 / E-AC-3 / DTS / TrueHD) is optional in the build, so it is looked up by name. */
  private boolean ffmpegReady() {
    try {
      Class<?> c = Class.forName("androidx.media3.decoder.ffmpeg.FfmpegLibrary");
      return Boolean.TRUE.equals(c.getMethod("isAvailable").invoke(null));
    } catch (Throwable e) { return false; }
  }

  private JSONArray displayHdr() {
    JSONArray a = new JSONArray();
    try {
      if (Build.VERSION.SDK_INT < 24) return a;
      Display d = getWindowManager().getDefaultDisplay();
      Display.HdrCapabilities hc = d.getHdrCapabilities();
      if (hc == null) return a;
      for (int t : hc.getSupportedHdrTypes()) {
        if (t == Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) a.put("dolby-vision");
        else if (t == Display.HdrCapabilities.HDR_TYPE_HDR10) a.put("hdr10");
        else if (t == Display.HdrCapabilities.HDR_TYPE_HLG) a.put("hlg");
        else if (t == Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS) a.put("hdr10+");
      }
    } catch (Throwable ignored) {}
    return a;
  }

  /** Which compressed sound formats the CURRENT output (HDMI / AV receiver) accepts as they are. A phone speaker or Bluetooth accepts none. */
  private JSONObject audioOut() {
    JSONObject o = new JSONObject();
    try {
      boolean hdmi = false, ac3 = false, eac3 = false, joc = false, dts = false, dtshd = false, truehd = false;
      if (Build.VERSION.SDK_INT >= 23) {
        AudioManager a = audio();
        AudioDeviceInfo[] ds = a.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        for (AudioDeviceInfo d : ds) {
          int ty = d.getType();
          if (ty == AudioDeviceInfo.TYPE_HDMI || ty == AudioDeviceInfo.TYPE_HDMI_ARC || ty == 29) hdmi = true;
          for (int e : d.getEncodings()) {
            if (e == AudioFormat.ENCODING_AC3) ac3 = true;
            else if (e == AudioFormat.ENCODING_E_AC3) eac3 = true;
            else if (e == AudioFormat.ENCODING_E_AC3_JOC) joc = true;
            else if (e == AudioFormat.ENCODING_DTS) dts = true;
            else if (e == AudioFormat.ENCODING_DTS_HD) dtshd = true;
            else if (e == AudioFormat.ENCODING_DOLBY_TRUEHD) truehd = true;
          }
        }
      }
      o.put("hdmi", hdmi);
      o.put("ac3", ac3);
      o.put("eac3", eac3);
      o.put("eac3joc", joc);
      o.put("dts", dts);
      o.put("dtshd", dtshd);
      o.put("truehd", truehd);
    } catch (Throwable ignored) {}
    return o;
  }

  private String buildCaps() {
    JSONObject o = new JSONObject();
    try {
      o.put("platform", "android");
      o.put("sdk", Build.VERSION.SDK_INT);
      o.put("device", Build.MANUFACTURER + " " + Build.MODEL);
      o.put("avc", codecInfo("video/avc"));
      o.put("hevc", codecInfo("video/hevc"));
      o.put("av1", codecInfo("video/av01"));
      o.put("dolbyVision", codecInfo("video/dolby-vision"));
      o.put("ac3", codecInfo("audio/ac3"));
      o.put("eac3", codecInfo("audio/eac3"));
      o.put("dts", codecInfo("audio/vnd.dts"));
      o.put("truehd", codecInfo("audio/true-hd"));
      o.put("ffmpegAudio", ffmpegReady());
      o.put("displayHdr", displayHdr());
      o.put("audioOut", audioOut());
    } catch (Throwable ignored) {}
    return o.toString();
  }

  private String doLatest(String repo) {
    try {
      HttpURLConnection c = (HttpURLConnection) new URL("https://github.com/" + repo + "/releases/latest").openConnection();
      c.setInstanceFollowRedirects(false);
      c.setConnectTimeout(7000);
      c.setReadTimeout(7000);
      c.setRequestProperty("User-Agent", "KinoraApp");
      int code = c.getResponseCode();
      String loc = c.getHeaderField("Location");
      c.disconnect();
      if (loc != null) {
        int i = loc.lastIndexOf("/tag/");
        if (i >= 0) return new JSONObject().put("tag", java.net.URLDecoder.decode(loc.substring(i + 5), "UTF-8")).toString();
      }
      return new JSONObject().put("err", "no release found (" + code + ")").toString();
    } catch (Throwable e) {
      try { return new JSONObject().put("err", String.valueOf(e)).toString(); } catch (Throwable x) { return "{\"err\":\"x\"}"; }
    }
  }

  // When the update finishes downloading, open the installer straight away.
  private final BroadcastReceiver dlDone = new BroadcastReceiver() {
    @Override
    public void onReceive(Context ctx, Intent in) {
      try {
        long id = in.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
        if (id < 0 || id != updId) return;
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        Uri u = dm.getUriForDownloadedFile(id);
        if (u == null) return;
        if (!canInstallApks()) { openInstallSettings(); return; }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(u, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(i);
      } catch (Throwable ignored) {}
    }
  };

  // ---------------------------------------------------------------- probe
  private String doProbe(String url, String headersJson) {
    long t0 = System.nanoTime();
    try {
      Map<String, String> h = parseHeaders(headersJson);
      String cur = cleanUrl(url);
      HttpURLConnection c = null;
      int code = 0;
      for (int hop = 0; hop < 6; hop++) {
        c = (HttpURLConnection) new URL(cur).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(6000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Range", "bytes=0-2047");
        boolean ua = false;
        for (Map.Entry<String, String> e : h.entrySet()) { c.setRequestProperty(e.getKey(), e.getValue()); if ("user-agent".equalsIgnoreCase(e.getKey())) ua = true; }
        if (!ua) c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36");
        code = c.getResponseCode();
        if (code >= 300 && code < 400) {
          String loc = c.getHeaderField("Location");
          c.disconnect();
          if (loc == null) break;
          cur = new URL(new URL(cur), loc).toString();
          continue;
        }
        break;
      }
      long ttfb = (System.nanoTime() - t0) / 1000000L;
      String ct = c.getContentType() == null ? "" : c.getContentType().toLowerCase(Locale.ROOT);
      String cr = c.getHeaderField("Content-Range");
      String cl = c.getHeaderField("Content-Length");
      boolean range = code == 206 || (c.getHeaderField("Accept-Ranges") != null && c.getHeaderField("Accept-Ranges").toLowerCase(Locale.ROOT).contains("bytes"));
      long total = 0;
      try { if (cr != null && cr.contains("/")) total = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); else if (cl != null && code == 200) total = Long.parseLong(cl.trim()); } catch (Throwable ignored) {}
      boolean page = ct.contains("text/html") || ct.contains("application/json") || ct.contains("text/plain");
      boolean ok = code >= 200 && code < 300 && !page;
      byte[] b = new byte[2048];
      long first = ttfb;
      if (ok) {
        InputStream in = c.getInputStream();
        int n = in.read(b);
        first = (System.nanoTime() - t0) / 1000000L;
        in.close();
        if (n <= 0) ok = false;
      }
      c.disconnect();
      return new JSONObject().put("ok", ok).put("code", code).put("ms", first).put("ttfb", ttfb).put("range", range).put("size", total).put("type", ct).toString();
    } catch (Throwable e) {
      try { return new JSONObject().put("ok", false).put("code", 0).put("ms", (System.nanoTime() - t0) / 1000000L).put("err", String.valueOf(e)).toString(); } catch (Throwable x) { return "{\"ok\":false}"; }
    }
  }

  private Map<String, String> parseHeaders(String headersJson) {
    Map<String, String> hdr = new HashMap<>();
    try {
      JSONObject jo = new JSONObject(headersJson == null || headersJson.isEmpty() ? "{}" : headersJson);
      Iterator<String> it = jo.keys();
      while (it.hasNext()) {
        String k = it.next();
        String v = jo.optString(k, "");
        if (k == null || k.isEmpty() || v == null) continue;
        hdr.put(k, v);
      }
    } catch (Exception ignored) {}
    return hdr;
  }

  // ---------------------------------------------------------------- engines
  private boolean ensureVlc() {
    if (vlc != null) return true;
    if (vlcMissing || vlcOff) return false;
    try {
      Class<?> k = Class.forName("app.kinora.player.VlcEngine");
      vlc = (KEngine) k.getConstructor(Activity.class, ViewGroup.class).newInstance(this, (ViewGroup) web.getParent());
      return true;
    } catch (Throwable e) {
      vlcMissing = true;
      return false;
    }
  }

  private boolean ensurePlayer() {
    if (player != null) return true;
    try {
      DefaultRenderersFactory rf = new DefaultRenderersFactory(this)
        .setExtensionRendererMode(ffOff ? DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF : DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        .setEnableDecoderFallback(true);
      DefaultLoadControl lc = new DefaultLoadControl.Builder()
        .setBufferDurationsMs(12000, 45000, 500, 1500)
        .setTargetBufferBytes(40 * 1024 * 1024)
        .setBackBuffer(30000, true)
        .setPrioritizeTimeOverSizeThresholds(true)
        .build();
      DefaultTrackSelector ts = new DefaultTrackSelector(this);
      ts.setParameters(ts.buildUponParameters()
        .setExceedRendererCapabilitiesIfNecessary(true)
        .setAllowVideoMixedMimeTypeAdaptiveness(true)
        .setAllowVideoNonSeamlessAdaptiveness(true)
        .build());
      player = new ExoPlayer.Builder(this, rf).setLoadControl(lc).setTrackSelector(ts).build();
      player.setSeekParameters(SeekParameters.CLOSEST_SYNC);
      player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
      player.setHandleAudioBecomingNoisy(true);
      // A TextureView inside an aspect-ratio frame, behind the see-through page.
      box = new FrameLayout(this);
      box.setBackgroundColor(Color.BLACK);
      box.setKeepScreenOn(true);
      arl = new AspectRatioFrameLayout(this);
      arl.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
      tv = new TextureView(this);
      arl.addView(tv, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
      box.addView(arl, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
      player.setVideoTextureView(tv);
      ViewGroup root = (ViewGroup) web.getParent();
      root.addView(box, 0, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
      box.setVisibility(View.GONE);
      player.addListener(new Player.Listener() {
        @Override
        public void onVideoSizeChanged(VideoSize v) {
          try { if (v.width > 0 && v.height > 0) arl.setAspectRatio(v.width * v.pixelWidthHeightRatio / v.height); } catch (Throwable ignored) {}
        }

        @Override
        public void onPlaybackStateChanged(int state) {
          if (state == Player.STATE_READY) netRetries = 0;
        }

        @Override
        public void onPlayerError(PlaybackException e) {
          int c = e.errorCode;
          boolean decoder = c == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED || c == PlaybackException.ERROR_CODE_DECODING_FAILED
            || c == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED || c == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED;
          boolean codec = decoder || c == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
            || c == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED || c == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
            || c == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED || c == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED;
          try {
            if (c == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) { player.seekToDefaultPosition(); player.prepare(); return; }
            if (decoder && !retried) {
              retried = true;
              long p = player.getCurrentPosition();
              player.prepare();
              if (p > 0) player.seekTo(p);
              player.setPlayWhenReady(true);
              return;
            }
            // ExoPlayer cannot decode this: VLC takes the same stream from the same spot, the page notices nothing.
            // a dropped connection or a timeout: the same stream again from the same spot, three times, a little later each time
            boolean net = c == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED || c == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
              || c == PlaybackException.ERROR_CODE_IO_UNSPECIFIED || c == PlaybackException.ERROR_CODE_TIMEOUT;
            if (net && netRetries < 3 && player != null) {
              netRetries++;
              final long at = player.getCurrentPosition();
              handler.postDelayed(() -> {
                try { if (player != null) { player.prepare(); if (at > 0) player.seekTo(at); player.setPlayWhenReady(true); } } catch (Throwable ignored2) {}
              }, 700L * netRetries);
              return;
            }
            // the host refused this kind of request (400, 401, 403, 406, 416, 429): the same link again, first with browser-like headers, then with the bare minimum
            Throwable cz = e.getCause();
            if (cz instanceof HttpDataSource.InvalidResponseCodeException && httpTry < 2 && player != null) {
              int rc = ((HttpDataSource.InvalidResponseCodeException) cz).responseCode;
              if (rc == 400 || rc == 401 || rc == 403 || rc == 406 || rc == 416 || rc == 428 || rc == 429 || rc == 451) {
                // 428 (and the 403 that follows a browser-style retry) means the host dislikes BROWSER user agents: skip straight to the plain one
                httpTry = (rc == 428) ? 2 : httpTry + 1;
                final long at2 = player.getCurrentPosition();
                handler.postDelayed(() -> { try { startExo(lastUrl, parseHeaders(lastHdr), at2, lastRate); } catch (Throwable ignored3) {} }, rc == 429 ? 2500L : 150L);
                return;
              }
            }
            if (codec && fallbackToVlc(player.getCurrentPosition())) return;
          } catch (Throwable ignored) {}
          err = humanError(e);
        }

        @Override
        public void onTracksChanged(Tracks tracks) {
          try {
            boolean va = false, vs = false, aa = false, as = false;
            for (Tracks.Group g : tracks.getGroups()) {
              if (g.length == 0) continue;
              if (g.getType() == C.TRACK_TYPE_VIDEO) { va = true; if (g.isSupported(false)) vs = true; }
              else if (g.getType() == C.TRACK_TYPE_AUDIO) { aa = true; if (g.isSupported(false)) as = true; }
            }
            if (!err.isEmpty() || useVlc) return;
            if ((va && !vs) || (aa && !as)) {
              if (fallbackToVlc(player.getCurrentPosition())) return;
              err = va && !vs ? "DECODING_FORMAT_UNSUPPORTED: video codec not supported on this phone" : "DECODING_FORMAT_UNSUPPORTED: audio codec not supported on this phone";
            }
          } catch (Throwable ignored) {}
        }
      });
      return true;
    } catch (Throwable e) {
      fail("Could not start the player: " + e);
      try { if (player != null) player.release(); } catch (Throwable ignored) {}
      player = null; box = null; arl = null; tv = null;
      return false;
    }
  }

  private boolean fallbackToVlc(long posMs) {
    if (triedVlc || useVlc || !ensureVlc()) return false;
    triedVlc = true;
    startVlc(lastUrl, parseHeaders(lastHdr), posMs, lastRate);
    return true;
  }

  private void doLoad(String url, String headersJson, long startMs, float rate, String mode) {
    try {
      if (nativeOff) { fail("NATIVE_OFF: native player disabled after repeated crashes"); return; }
      err = "";
      stateJson = IDLE;
      retried = false;
      netRetries = 0;
      httpTry = 0;
      triedVlc = false;
      lastUrl = url; lastHdr = headersJson == null ? "{}" : headersJson; lastRate = rate > 0 ? rate : 1f;
      Map<String, String> hdr = parseHeaders(headersJson);
      if ("vlc".equals(mode) && ensureVlc()) { triedVlc = true; startVlc(url, hdr, startMs, lastRate); return; }
      startExo(url, hdr, startMs, lastRate);
    } catch (Throwable e) {
      fail("Could not start the player: " + e);
    }
  }

  // How the app talks to video hosts: IPv4 first (many hosts publish a broken IPv6 address), tolerant of expired / self-signed certificates
  // (video hosts only; a video carries nothing secret), and an Authorization header that survives a redirect to another host.
  private static okhttp3.OkHttpClient streamClient(final Map<String, String> h) {
    try {
      final javax.net.ssl.X509TrustManager tm = new javax.net.ssl.X509TrustManager() {
        public void checkClientTrusted(java.security.cert.X509Certificate[] c, String a) {}
        public void checkServerTrusted(java.security.cert.X509Certificate[] c, String a) {}
        public java.security.cert.X509Certificate[] getAcceptedIssuers() { return new java.security.cert.X509Certificate[0]; }
      };
      javax.net.ssl.SSLContext sc = javax.net.ssl.SSLContext.getInstance("TLS");
      sc.init(null, new javax.net.ssl.TrustManager[] { tm }, new java.security.SecureRandom());
      okhttp3.OkHttpClient.Builder b = new okhttp3.OkHttpClient.Builder()
        .dns(new okhttp3.Dns() {
          public java.util.List<java.net.InetAddress> lookup(String host) throws java.net.UnknownHostException {
            java.util.List<java.net.InetAddress> l = new java.util.ArrayList<>(okhttp3.Dns.SYSTEM.lookup(host));
            java.util.Collections.sort(l, (x, y) -> (x instanceof java.net.Inet4Address ? 0 : 1) - (y instanceof java.net.Inet4Address ? 0 : 1));
            return l;
          }
        })
        .sslSocketFactory(sc.getSocketFactory(), tm)
        .hostnameVerifier((host, session) -> true)
        .followRedirects(true).followSslRedirects(true).retryOnConnectionFailure(true)
        .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(25, java.util.concurrent.TimeUnit.SECONDS);
      String auth = null;
      for (Map.Entry<String, String> e : h.entrySet()) if ("authorization".equalsIgnoreCase(e.getKey())) auth = e.getValue();
      if (auth != null) {
        final String a = auth;
        b.addNetworkInterceptor(chain -> {
          okhttp3.Request r = chain.request();
          return chain.proceed(r.header("Authorization") == null ? r.newBuilder().header("Authorization", a).build() : r);
        });
      }
      return b.build();
    } catch (Throwable t) {
      return new okhttp3.OkHttpClient();
    }
  }

  private void startExo(String url, Map<String, String> hdr, long startMs, float rate) {
    try {
      if (vlc != null) { try { vlc.stop(); } catch (Throwable ignored) {} }
      useVlc = false;
      if (!ensurePlayer()) {
        // No ExoPlayer at all: try VLC before giving up
        if (!triedVlc && ensureVlc()) { triedVlc = true; startVlc(url, hdr, startMs, rate); }
        return;
      }
      err = "";
      url = cleanUrl(url);
      String ua = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36";
      Map<String, String> h2 = new HashMap<>();
      for (Map.Entry<String, String> e : hdr.entrySet()) { if ("user-agent".equalsIgnoreCase(e.getKey())) ua = e.getValue(); else h2.put(e.getKey(), e.getValue()); }
      String lowU = url.toLowerCase(Locale.ROOT);
      boolean manifest = lowU.contains(".m3u8") || lowU.contains(".mpd") || lowU.contains(".ism");
      // try 2 (after a 400/401/403/406/416): only the user agent, in case a header from the add-on is what the host dislikes
      if (httpTry >= 2) { h2.clear(); ua = "Kinora/2"; }
      // try 1 and 2: what a browser sends (many hosts answer 400/403 to a bare request), and a range from the start for plain files
      if (httpTry == 1) {
        try {
          URL uu = new URL(url);
          if (!hasKey(h2, "Referer")) h2.put("Referer", uu.getProtocol() + "://" + uu.getHost() + "/");
          if (!hasKey(h2, "Accept")) h2.put("Accept", "*/*");
          if (!hasKey(h2, "Accept-Language")) h2.put("Accept-Language", "en-US,en;q=0.9");
          if (!manifest && !hasKey(h2, "Range")) h2.put("Range", "bytes=0-");
        } catch (Throwable ignored) {}
      }
      // slow hosts are common: give them time instead of failing a source that would have started a few seconds later
      OkHttpDataSource.Factory hf = new OkHttpDataSource.Factory(streamClient(h2))
        .setUserAgent(ua)
        .setDefaultRequestProperties(h2);
      MediaItem.Builder mi = new MediaItem.Builder().setUri(url);
      String low = url.toLowerCase(Locale.ROOT);
      // the file name decides first; when a link has no extension, the type the page found out from the host's own answer is used
      if (low.contains(".m3u8") || "application/x-mpegURL".equals(pendingMime)) mi.setMimeType(MimeTypes.APPLICATION_M3U8);
      else if (low.contains(".mpd") || "application/dash+xml".equals(pendingMime)) mi.setMimeType(MimeTypes.APPLICATION_MPD);
      else if (low.contains(".ism") || "application/vnd.ms-sstr+xml".equals(pendingMime)) mi.setMimeType(MimeTypes.APPLICATION_SS);
      MediaSource ms = new DefaultMediaSourceFactory(hf).createMediaSource(mi.build());
      player.stop();
      player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
        .clearOverrides().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).build());
      player.setMediaSource(ms, startMs > 0 ? startMs : C.TIME_UNSET);
      player.setPlaybackSpeed(rate > 0 ? rate : 1f);
      player.prepare();
      player.setPlayWhenReady(true);
      mark(true);
      box.setVisibility(View.VISIBLE);
      web.setBackgroundColor(Color.TRANSPARENT);
      handler.removeCallbacksAndMessages(null);
      handler.post(this::poll);
    } catch (Throwable e) {
      fail("Could not start the player: " + e.getMessage());
    }
  }

  private void startVlc(String url, Map<String, String> hdr, long startMs, float rate) {
    try {
      if (!ensureVlc()) { fail("VLC_MISSING: no VLC engine in this build"); return; }
      if (player != null) { try { player.stop(); player.clearMediaItems(); } catch (Throwable ignored) {} }
      if (box != null) box.setVisibility(View.GONE);
      useVlc = true;
      err = "";
      vlc.load(url, hdr, startMs, rate);
      mark(true);
      web.setBackgroundColor(Color.TRANSPARENT);
      handler.removeCallbacksAndMessages(null);
      handler.post(this::poll);
    } catch (Throwable e) {
      useVlc = false;
      fail("VLC_ERROR: " + e.getMessage());
    }
  }

  private void doStop() {
    try {
      handler.removeCallbacksAndMessages(null);
      if (player != null) { player.stop(); player.clearMediaItems(); }
      if (vlc != null) vlc.stop();
      if (box != null) box.setVisibility(View.GONE);
      if (web != null) web.setBackgroundColor(Color.parseColor("#07080b"));
    } catch (Throwable ignored) {}
    useVlc = false;
    mark(false);
    stateJson = IDLE;
  }

  private String audioName(Format f, int n) {
    String lang = "";
    if (f.label != null && !f.label.isEmpty()) lang = f.label;
    else if (f.language != null && !"und".equals(f.language)) lang = new Locale(f.language).getDisplayLanguage(Locale.ENGLISH);
    else lang = "Track " + (n + 1);
    String m = f.sampleMimeType == null ? "" : f.sampleMimeType;
    String c = m.contains("eac3") ? "E-AC3" : m.contains("ac3") ? "AC3" : m.contains("true-hd") ? "TrueHD" : m.contains("dts") || m.contains("vnd.dts") ? "DTS" : m.contains("mp4a") ? "AAC" : m.contains("opus") ? "Opus" : "";
    String ch = f.channelCount > 2 ? (f.channelCount == 6 ? " 5.1" : f.channelCount == 8 ? " 7.1" : "") : "";
    return lang + (c.isEmpty() ? "" : " \u00b7 " + c + ch);
  }

  private void poll() {
    try {
      if (useVlc && vlc != null) {
        stateJson = vlc.state();
        pushPlug();
        handler.postDelayed(this::poll, 250);
        return;
      }
      if (player == null) return;
      JSONObject o = new JSONObject();
      o.put("s", player.getPlaybackState());
      o.put("pw", player.getPlayWhenReady());
      o.put("p", player.getCurrentPosition());
      long d = player.getDuration();
      o.put("d", d == C.TIME_UNSET ? 0 : d);
      o.put("b", player.getBufferedPosition());
      o.put("e", err);
      // A stream that cannot be seeked (no index, no range support): the page switches it to VLC when you try to seek.
      o.put("ns", player.getPlaybackState() == Player.STATE_READY && !player.isCurrentMediaItemSeekable());
      JSONArray a = new JSONArray(), t = new JSONArray();
      int ai = 0, ti = 0;
      for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
        int type = g.getType();
        if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_TEXT) continue;
        if (g.length == 0) continue;
        Format f = g.getTrackFormat(0);
        JSONObject j = new JSONObject();
        if (type == C.TRACK_TYPE_AUDIO) { j.put("n", audioName(f, ai++)); j.put("on", g.isSelected()); a.put(j); }
        else {
          String n = f.label != null && !f.label.isEmpty() ? f.label : (f.language != null && !"und".equals(f.language) ? new Locale(f.language).getDisplayLanguage(Locale.ENGLISH) : "Subtitles " + (ti + 1));
          ti++;
          j.put("n", n); j.put("on", g.isSelected()); t.put(j);
        }
      }
      o.put("a", a);
      o.put("t", t);
      // Playback lab: real video/audio format, decoder drops (read by the page, never shown)
      try {
        o.put("eng", "exo");
        Format vf = player.getVideoFormat();
        if (vf != null) {
          JSONObject vj = new JSONObject();
          vj.put("w", vf.width); vj.put("h", vf.height); vj.put("br", vf.bitrate); vj.put("fps", vf.frameRate);
          vj.put("mime", vf.sampleMimeType == null ? "" : vf.sampleMimeType);
          vj.put("codecs", vf.codecs == null ? "" : vf.codecs);
          if (vf.colorInfo != null) vj.put("tr", vf.colorInfo.colorTransfer);
          o.put("vf", vj);
        }
        Format af = player.getAudioFormat();
        if (af != null) {
          JSONObject aj = new JSONObject();
          aj.put("br", af.bitrate); aj.put("ch", af.channelCount);
          aj.put("mime", af.sampleMimeType == null ? "" : af.sampleMimeType);
          o.put("af", aj);
        }
        DecoderCounters dc = player.getVideoDecoderCounters();
        if (dc != null) { dc.ensureUpdated(); o.put("dr", dc.droppedBufferCount); o.put("rn", dc.renderedOutputBufferCount); }
      } catch (Throwable ignored) {}
      stateJson = o.toString();
    } catch (Throwable ignored) {}
    pushPlug();
    handler.postDelayed(this::poll, 250);
  }

  private void pickTrack(int type, int index) {
    try {
      if (player == null) return;
      if (type == C.TRACK_TYPE_TEXT && index < 0) {
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build());
        return;
      }
      int n = 0;
      for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
        if (g.getType() != type) continue;
        if (n++ == index) {
          player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(new TrackSelectionOverride(g.getMediaTrackGroup(), 0)).build());
          return;
        }
      }
    } catch (Throwable ignored) {}
  }

  @Override
  public void onPause() {
    super.onPause();
    try { if (useVlc && vlc != null) vlc.pause(); else if (player != null) player.setPlayWhenReady(false); } catch (Throwable ignored) {}
    mark(false);
  }

  @Override
  public void onDestroy() {
    handler.removeCallbacksAndMessages(null);
    mark(false);
    try { pool.shutdownNow(); } catch (Throwable ignored) {}
    try { unregisterReceiver(dlDone); } catch (Throwable ignored) {}
    try { if (player != null) { player.release(); player = null; } } catch (Throwable ignored) {}
    try { if (vlc != null) { vlc.release(); vlc = null; } } catch (Throwable ignored) {}
    super.onDestroy();
  }
}
