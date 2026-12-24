package com.example.quickrec;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;

public class MainActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 96, 48, 48);
        TextView tip = new TextView(this);
        tip.setText("1. 授予权限\n2. 开启无障碍服务 QuickRec\n3. 启动待命\n\n短按音量+：开始\n长按音量+：停止保存\n录制中快速按两次电源键：开/关闪光灯");
        box.addView(tip);
        add(box, "1. 授予权限", () -> requestPermissions(new String[]{
                Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
                "android.permission.POST_NOTIFICATIONS"}, 1));
        add(box, "2. 打开无障碍设置", () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        add(box, "3. 启动待命", () -> {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "请先授予相机和麦克风权限", Toast.LENGTH_SHORT).show();
                return;
            }
            startForegroundService(new Intent(this, RecService.class));
        });
        add(box, "退出待命", () -> stopService(new Intent(this, RecService.class)));
        setContentView(box);
    }
    private void add(LinearLayout box, String text, Runnable r) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setOnClickListener(v -> r.run());
        box.addView(btn);
    }
}
