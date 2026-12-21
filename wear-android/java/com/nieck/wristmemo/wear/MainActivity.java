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
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Locale;

/** Wear OS / Android 手表端主界面：开始/停止、计时、分片数、上传。 */
public class MainActivity extends Activity {
    private static final int REQ_RECORD = 1001;
    private static final int REQ_NOTIFY = 1002;

    private TextView statusView;
    private TextView clockView;
    private TextView infoView;
    private EditText endpointView;
    private Button toggleBtn;
    private Button uploadBtn;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            updateUi();
            handler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        requestPermissionsIfNeeded();
    }

    private View buildUi() {
        int pad = dp(12);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Color.parseColor("#0B0C10"));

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

        endpointView = new EditText(this);
        endpointView.setHint("http://192.168.1.10:8787/upload");
        endpointView.setTextSize(11f);
        endpointView.setTextColor(Color.WHITE);
        endpointView.setHintTextColor(Color.parseColor("#5C6270"));
        endpointView.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        endpointView.setSingleLine(true);
        SharedPreferences sp = getSharedPreferences("wm", MODE_PRIVATE);
        endpointView.setText(sp.getString("endpoint", ""));
        root.addView(endpointView);

        uploadBtn = new Button(this);
        uploadBtn.setText("上传待传分片");
        uploadBtn.setAllCaps(false);
        uploadBtn.setOnClickListener(v -> onUpload());
        root.addView(uploadBtn);

        return root;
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
        String endpoint = endpointView.getText().toString().trim();
        if (!endpoint.startsWith("http://") && !endpoint.startsWith("https://")) {
            Toast.makeText(this, "先填写服务端地址", Toast.LENGTH_SHORT).show();
            return;
        }
        getSharedPreferences("wm", MODE_PRIVATE).edit().putString("endpoint", endpoint).apply();
        Intent i = new Intent(this, RecorderService.class);
        i.setAction(RecorderService.ACTION_UPLOAD);
        i.putExtra(RecorderService.EXTRA_ENDPOINT, endpoint);
        startService(i);
        Toast.makeText(this, "开始上传…", Toast.LENGTH_SHORT).show();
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
        infoView.setText("分片 " + total + " · 待传 " + pending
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
