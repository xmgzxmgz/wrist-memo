package com.nieck.wristmemo.wear;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 前台服务分段录音：每 60 秒切一个文件，后台常驻。
 * 增强：能量 VAD（静音整片丢弃）、分片 sidecar JSON、S3 兼容直传 / HTTP POST、上传后可选删除、开机自启。
 * Android 10+ 用 OGG/OPUS 16kbps（约 7MB/小时），旧系统退化为 MPEG_4/AAC 32kbps。
 */
public class RecorderService extends Service {
    public static final String ACTION_START = "com.nieck.wristmemo.wear.START";
    public static final String ACTION_STOP = "com.nieck.wristmemo.wear.STOP";
    public static final String ACTION_UPLOAD = "com.nieck.wristmemo.wear.UPLOAD";
    public static final String EXTRA_ENDPOINT = "endpoint";

    private static final String TAG = "WristMemo";
    private static final String CHANNEL_ID = "wm_rec";
    private static final long CHUNK_MS = 60_000L;
    private static final int MAX_FILES = 240;
    private static final String PREFS = "wm";
    private static final String PREF_SENT = "sent_names";
    private static final String PREF_ENDPOINT = "endpoint";
    private static final int DEFAULT_VAD_THRESHOLD = 1500;

    private static volatile boolean sRecording = false;
    private static volatile long sStartedAt = 0L;
    private static volatile String sLastError = "";
    private static volatile String sUploadMsg = "";
    private static volatile int sDroppedSilent = 0;

    private MediaRecorder recorder;
    private PowerManager.WakeLock wakeLock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int chunkSeq = 0;
    private File currentFile;
    private long chunkStartMs = 0L;
    private int chunkPeak = 0;
    private boolean chunkHasSpeech = false;

    private final Runnable rotateTask = new Runnable() {
        @Override public void run() {
            if (!sRecording) return;
            rotate();
            handler.postDelayed(this, CHUNK_MS);
        }
    };

    // 每 500ms 采样一次峰值幅度，用于 VAD 判定
    private final Runnable ampTask = new Runnable() {
        @Override public void run() {
            if (!sRecording) return;
            MediaRecorder mr = recorder;
            if (mr != null) {
                try {
                    int amp = mr.getMaxAmplitude();
                    if (amp > chunkPeak) chunkPeak = amp;
                    if (amp >= vadThreshold()) chunkHasSpeech = true;
                } catch (Exception ignored) {}
            }
            handler.postDelayed(this, 500L);
        }
    };

    public static boolean isRecording() { return sRecording; }
    public static long startedAt() { return sStartedAt; }
    public static String lastError() { return sLastError; }
    public static String uploadMessage() { return sUploadMsg; }
    public static int droppedSilent() { return sDroppedSilent; }

    public static File recordDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "rec");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_START.equals(action)) {
            startRecording();
        } else if (ACTION_STOP.equals(action)) {
            stopRecording(true);
        } else if (ACTION_UPLOAD.equals(action)) {
            final String endpoint = intent.getStringExtra(EXTRA_ENDPOINT);
            if (endpoint != null) {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_ENDPOINT, endpoint).apply();
            }
            new Thread(() -> uploadAll(endpoint)).start();
        }
        return START_STICKY;
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "腕记录音", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("后台分段录音");
                nm.createNotificationChannel(ch);
            }
        }
    }

    private Notification buildNotification() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setContentTitle("腕记正在录音")
                .setContentText("每 60 秒自动切分，静音片自动丢弃")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .build();
    }

    private int vadThreshold() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getInt("vad_threshold", DEFAULT_VAD_THRESHOLD);
    }

    private void startRecording() {
        if (sRecording) return;
        sLastError = "";
        sStartedAt = System.currentTimeMillis();
        sRecording = true;
        ensureChannel();
        try {
            startForeground(1, buildNotification());
        } catch (Exception e) {
            Log.w(TAG, "startForeground failed", e);
        }
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wristmemo:rec");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(6 * 60 * 60 * 1000L);
        }
        if (startNewRecorder()) {
            handler.postDelayed(rotateTask, CHUNK_MS);
            handler.postDelayed(ampTask, 500L);
        } else {
            stopRecording(true);
        }
    }

    private boolean startNewRecorder() {
        File dir = recordDir(this);
        boolean useOpus = Build.VERSION.SDK_INT >= 29;
        String ext = useOpus ? ".opus" : ".m4a";
        String name = "wm-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date())
                + "-" + (chunkSeq++) + ext;
        File out = new File(dir, name);
        MediaRecorder mr = new MediaRecorder();
        try {
            mr.setAudioSource(MediaRecorder.AudioSource.MIC);
            if (useOpus) {
                mr.setOutputFormat(MediaRecorder.OutputFormat.OGG);
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS);
                mr.setAudioSamplingRate(16000);
                mr.setAudioChannels(1);
                mr.setAudioEncodingBitRate(16000);
            } else {
                mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                mr.setAudioSamplingRate(16000);
                mr.setAudioChannels(1);
                mr.setAudioEncodingBitRate(32000);
            }
            mr.setOutputFile(out.getAbsolutePath());
            mr.prepare();
            mr.start();
            recorder = mr;
            currentFile = out;
            chunkStartMs = System.currentTimeMillis();
            chunkPeak = 0;
            chunkHasSpeech = false;
            prune(dir);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "startNewRecorder failed", e);
            sLastError = "录音启动失败: " + e.getClass().getSimpleName() + " " + e.getMessage();
            try { mr.release(); } catch (Exception ignored) {}
            recorder = null;
            return false;
        }
    }

    private void rotate() {
        MediaRecorder mr = recorder;
        recorder = null;
        if (mr != null) {
            try { mr.stop(); } catch (Exception e) { Log.w(TAG, "stop failed", e); }
            try { mr.release(); } catch (Exception ignored) {}
        }
        finalizeChunk();
        if (sRecording) startNewRecorder();
    }

    private void finalizeChunk() {
        File f = currentFile;
        currentFile = null;
        if (f == null || !f.exists()) return;
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean vadEnabled = sp.getBoolean("vad_enabled", true);
        if (vadEnabled && !chunkHasSpeech) {
            // 整片无人声：直接丢弃，省电省空间
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            sDroppedSilent++;
            return;
        }
        long end = System.currentTimeMillis();
        String meta = "{\"name\":\"" + f.getName() + "\",\"start\":" + chunkStartMs + ",\"end\":" + end
                + ",\"durationMs\":" + Math.max(0, end - chunkStartMs)
                + ",\"peak\":" + chunkPeak + ",\"size\":" + f.length()
                + ",\"vad\":\"" + (vadEnabled ? "energy" : "off") + "\"}";
        try (FileOutputStream fos = new FileOutputStream(new File(f.getParentFile(), f.getName() + ".json"))) {
            fos.write(meta.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w(TAG, "sidecar write failed", e);
        }
    }

    private void prune(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        List<File> audio = new ArrayList<>();
        for (File f : files) if (isAudio(f)) audio.add(f);
        if (audio.size() <= MAX_FILES) return;
        audio.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < audio.size() - MAX_FILES; i++) {
            File f = audio.get(i);
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            //noinspection ResultOfMethodCallIgnored
            new File(f.getParentFile(), f.getName() + ".json").delete();
        }
    }

    private static boolean isAudio(File f) {
        if (f == null || !f.isFile()) return false;
        String n = f.getName();
        return n.endsWith(".opus") || n.endsWith(".m4a");
    }

    private void stopRecording(boolean foreground) {
        boolean was = sRecording;
        sRecording = false;
        handler.removeCallbacks(rotateTask);
        handler.removeCallbacks(ampTask);
        MediaRecorder mr = recorder;
        recorder = null;
        if (mr != null) {
            try { mr.stop(); } catch (Exception e) { Log.w(TAG, "stop failed", e); }
            try { mr.release(); } catch (Exception ignored) {}
        }
        finalizeChunk();
        if (wakeLock != null) {
            try { if (wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
            wakeLock = null;
        }
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
        if (foreground && !was) stopSelf();
    }

    private S3Uploader.Config s3Config() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        return new S3Uploader.Config(
                sp.getString("s3_endpoint", ""),
                sp.getString("s3_bucket", ""),
                sp.getString("s3_region", "us-east-1"),
                sp.getString("s3_ak", ""),
                sp.getString("s3_sk", ""),
                sp.getString("s3_prefix", "rec/"));
    }

    private void uploadAll(String endpoint) {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        S3Uploader.Config s3 = s3Config();
        boolean useS3 = s3.valid();
        if (!useS3 && (endpoint == null || endpoint.trim().isEmpty())) {
            sUploadMsg = "未配置服务端地址或 S3";
            return;
        }
        Set<String> sent = new HashSet<>(sp.getStringSet(PREF_SENT, new HashSet<>()));
        File[] files = recordDir(this).listFiles();
        if (files == null) { sUploadMsg = "没有分片"; return; }
        List<File> list = new ArrayList<>();
        for (File f : files) if (isAudio(f) && !sent.contains(f.getName())) list.add(f);
        list.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        if (list.isEmpty()) { sUploadMsg = "没有待传分片"; return; }
        boolean deleteAfter = sp.getBoolean("delete_after_upload", false);
        int ok = 0, fail = 0;
        for (File f : list) {
            if (isCurrentChunk(f)) continue;
            boolean success;
            if (useS3) {
                success = S3Uploader.upload(s3, f, s3.prefix + f.getName());
            } else {
                success = uploadHttp(f, endpoint.trim());
            }
            if (success) {
                File sidecar = new File(f.getParentFile(), f.getName() + ".json");
                if (sidecar.exists()) {
                    if (useS3) S3Uploader.upload(s3, sidecar, s3.prefix + sidecar.getName());
                    else uploadHttp(sidecar, endpoint.trim());
                }
                sent.add(f.getName());
                sp.edit().putStringSet(PREF_SENT, sent).apply();
                ok++;
                if (deleteAfter) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                    //noinspection ResultOfMethodCallIgnored
                    sidecar.delete();
                }
            } else {
                fail++;
                break;
            }
        }
        sUploadMsg = "上传成功 " + ok + (fail > 0 ? "，失败 " + fail : "");
        Log.i(TAG, sUploadMsg);
    }

    private boolean isCurrentChunk(File f) {
        return System.currentTimeMillis() - f.lastModified() < 2000L;
    }

    private boolean uploadHttp(File f, String endpoint) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(endpoint);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Content-Type", "application/octet-stream");
            conn.setRequestProperty("X-File-Name", URLEncoder.encode(f.getName(), "UTF-8").replace("+", "%20"));
            conn.setFixedLengthStreamingMode((int) f.length());
            try (OutputStream os = conn.getOutputStream()) {
                byte[] buf = new byte[8192];
                try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
            }
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            Log.w(TAG, "upload failed " + f.getName(), e);
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
