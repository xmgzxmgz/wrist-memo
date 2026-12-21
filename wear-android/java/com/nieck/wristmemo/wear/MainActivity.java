package com.nieck.wristmemo.wear;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Locale;

/** Wear OS / Android 手表端主界面：开始/停止、计时、分片数、HTTP/S3 上传、VAD 与开机自启开关。 */
public class MainActivity extends Activity {
    private static final int REQ_RECORD = 1001;
    private static final int REQ_NOTIFY = 1002;

    private TextView statusView;
    private TextView clockView;
    private TextView infoView;
    private EditText endpointView;
    private EditText s3EndpointView, s3BucketView, s3RegionView, s3AkView, s3SkView;
    private CheckBox vadBox, bootBox, deleteBox;
    private Button toggleBtn;
    private Button uploadBtn;
    private SharedPreferences sp;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            updateUi();
            handler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sp = getSharedPreferences("wm", MODE_PRIVATE);
        setContentView(buildUi());
        requestPermissionsIfNeeded();
    }

    private View buildUi() {
        int pad = dp(10);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0B0C10"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        statusView = new TextView(this);
        statusView.setText("待机");
        statusView.setTextColor(Color.parseColor("#FF8A00"));
        statusView.setTextSize(16f);
        statusView.setGravity(Gravity.CENTER);
        root.addView(statusView);

        clockView = new TextView(this);
        clockView.setText("00:00:00");
        clockView.setTextColor(Color.WHITE);
        clockView.setTextSize(30f);
        clockView.setGravity(Gravity.CENTER);
        root.addView(clockView);

        infoView = new TextView(this);
        infoView.setText("分片 0 · 待传 0");
        infoView.setTextColor(Color.parseColor("#8A8F9C"));
        infoView.setTextSize(11f);
        infoView.setGravity(Gravity.CENTER);
        root.addView(infoView);

        toggleBtn = new Button(this);
        toggleBtn.setText("开始录音");
        toggleBtn.setAllCaps(false);
        toggleBtn.setOnClickListener(v -> onToggle());
        root.addView(toggleBtn);

        endpointView = edit("endpoint", "HTTP 上传地址 http://ip:8787/upload", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        root.addView(endpointView);

        uploadBtn = new Button(this);
        uploadBtn.setText("上传待传分片");
        uploadBtn.setAllCaps(false);
        uploadBtn.setOnClickListener(v -> onUpload());
        root.addView(uploadBtn);

        vadBox = check("vad_enabled", "VAD 过滤静音片（默认开）", true);
        root.addView(vadBox);
        deleteBox = check("delete_after_upload", "上传成功后删除手表分片", false);
        root.addView(deleteBox);
        bootBox = check("auto_record", "开机自动继续录音", false);
        root.addView(bootBox);

        TextView s3title = new TextView(this);
        s3title.setText("S3 兼容直传（填了则优先于 HTTP）");
        s3title.setTextColor(Color.parseColor("#8A8F9C"));
        s3title.setTextSize(11f);
        s3title.setPadding(0, dp(8), 0, 0);
        root.addView(s3title);

        s3EndpointView = edit("s3_endpoint", "S3 Endpoint，如 https://s3.cn-north-1.qiniucs.com", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        root.addView(s3EndpointView);
        s3BucketView = edit("s3_bucket", "Bucket", InputType.TYPE_CLASS_TEXT);
        root.addView(s3BucketView);
        s3RegionView = edit("s3_region", "Region（默认 us-east-1）", InputType.TYPE_CLASS_TEXT);
        root.addView(s3RegionView);
        s3AkView = edit("s3_ak", "AccessKey", InputType.TYPE_CLASS_TEXT);
        root.addView(s3AkView);
        s3SkView = edit("s3_sk", "SecretKey", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(s3SkView);
        EditText prefixView = edit("s3_prefix", "对象前缀（默认 rec/）", InputType.TYPE_CLASS_TEXT);
        root.addView(prefixView);

        Button saveBtn = new Button(this);
        saveBtn.setText("保存配置");
        saveBtn.setAllCaps(false);
        saveBtn.setOnClickListener(v -> saveConfig());
        root.addView(saveBtn);

        return scroll;
    }

    private EditText edit(String key, String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextSize(11f);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.parseColor("#5C6270"));
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setText(sp.getString(key, ""));
        e.setTag(key);
        return e;
    }

    private CheckBox check(String key, String label, boolean def) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setTextColor(Color.parseColor("#CFD4DF"));
        c.setTextSize(11f);
        c.setChecked(sp.getBoolean(key, def));
        c.setOnCheckedChangeListener((b, v) -> sp.edit().putBoolean(key, v).apply());
        return c;
    }

    private void saveConfig() {
        SharedPreferences.Editor ed = sp.edit();
        ed.putString("endpoint", endpointView.getText().toString().trim());
        ed.putString("s3_endpoint", s3EndpointView.getText().toString().trim());
        ed.putString("s3_bucket", s3BucketView.getText().toString().trim());
        ed.putString("s3_region", s3RegionView.getText().toString().trim());
        ed.putString("s3_ak", s3AkView.getText().toString().trim());
        ed.putString("s3_sk", s3SkView.getText().toString());
        ed.putBoolean("vad_enabled", vadBox.isChecked());
        ed.putBoolean("delete_after_upload", deleteBox.isChecked());
        ed.putBoolean("auto_record", bootBox.isChecked());
        ed.apply();
        Toast.makeText(this, "配置已保存", Toast.LENGTH_SHORT).show();
    }

    private void requestPermissionsIfNeeded() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD);
        }
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_RECORD && (grantResults.length == 0 || grantResults[0] != PackageManager.PERMISSION_GRANTED)) {
            Toast.makeText(this, "需要麦克风权限才能录音", Toast.LENGTH_LONG).show();
        }
    }

    private void onToggle() {
        saveConfig();
        boolean recording = RecorderService.isRecording();
        Intent i = new Intent(this, RecorderService.class);
        i.setAction(recording ? RecorderService.ACTION_STOP : RecorderService.ACTION_START);
        if (recording) {
            startService(i);
        } else {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_RECORD);
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        }
    }

    private void onUpload() {
        saveConfig();
        String endpoint = endpointView.getText().toString().trim();
        String s3e = s3EndpointView.getText().toString().trim();
        String s3b = s3BucketView.getText().toString().trim();
        String s3a = s3AkView.getText().toString().trim();
        String s3s = s3SkView.getText().toString();
        boolean s3ok = !s3e.isEmpty() && !s3b.isEmpty() && !s3a.isEmpty() && !s3s.isEmpty();
        if (!s3ok && !endpoint.startsWith("http")) {
            Toast.makeText(this, "先填写 HTTP 地址或完整 S3 配置", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, RecorderService.class);
        i.setAction(RecorderService.ACTION_UPLOAD);
        i.putExtra(RecorderService.EXTRA_ENDPOINT, endpoint);
        startService(i);
        Toast.makeText(this, s3ok ? "S3 上传中…" : "开始上传…", Toast.LENGTH_SHORT).show();
    }

    private void updateUi() {
        boolean rec = RecorderService.isRecording();
        statusView.setText(rec ? "正在录音" : "待机");
        statusView.setTextColor(Color.parseColor(rec ? "#FF8A00" : "#8A8F9C"));
        long sec = rec ? Math.max(0, (System.currentTimeMillis() - RecorderService.startedAt()) / 1000) : 0;
        clockView.setText(String.format(Locale.US, "%02d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60));
        toggleBtn.setText(rec ? "停止" : "开始录音");

        File dir = RecorderService.recordDir(this);
        File[] files = dir.listFiles();
        int total = 0, pending = 0;
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && (f.getName().endsWith(".opus") || f.getName().endsWith(".m4a"))) {
                    total++;
                    if (System.currentTimeMillis() - f.lastModified() > 5000) pending++;
                }
            }
        }
        String err = RecorderService.lastError();
        String msg = RecorderService.uploadMessage();
        infoView.setText("分片 " + total + " · 待传 " + pending + " · 静音丢弃 " + RecorderService.droppedSilent()
                + (msg != null && !msg.isEmpty() ? " · " + msg : "")
                + (err != null && !err.isEmpty() ? " · " + err : ""));
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }

    @Override protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refresh);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
