package com.nieck.wristmemo.wear;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/** 开机自启：若用户开启“开机自动录音”，重启后自动恢复常驻录音。 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        SharedPreferences sp = context.getSharedPreferences("wm", Context.MODE_PRIVATE);
        if (!sp.getBoolean("auto_record", false)) return;
        Intent i = new Intent(context, RecorderService.class);
        i.setAction(RecorderService.ACTION_START);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
        } catch (Exception e) {
            // Android 14+ 对后台启动麦克风类型前台服务有限制，失败时等用户手动打开应用
            android.util.Log.w("WristMemo", "boot auto-start rejected", e);
        }
    }
}
