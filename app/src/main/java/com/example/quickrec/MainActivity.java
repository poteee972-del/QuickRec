package com.example.quickrec;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;

public class MainActivity extends Activity {
    private TextView status;

    private void refresh() {
        String on = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        status.setText("\n相机权限：" + (cam ? "✅" : "❌")
                + "\n麦克风权限：" + (mic ? "✅" : "❌")
                + "\n无障碍服务：" + (on != null && on.contains(getPackageName() + "/") ? "✅" : "❌")
                + "\n待命：" + (RecService.instance != null ? "✅" : "❌") + "\n");
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        refresh();
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 96, 48, 48);
        TextView tip = new TextView(this);
        tip.setText("1. 授予权限\n2. 开启无障碍服务 QuickRec\n3. 启动待命\n\n待命后，音量+/－键将不再调节系统音量（亮屏、息屏都可用）：\n单击音量+：开始录像\n录制中快按两次音量+：停止保存\n录制中长按音量+：开/关闪光灯（仅限正在用后置摄像头、且该机型有闪光灯时）\n单击音量－：切换前/后摄像头（录制中切换会先保存当前这段，再自动开始新的一段）");
        box.addView(tip);

        status = new TextView(this);
        box.addView(status);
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
            status.postDelayed(this::refresh, 500);
        });
        add(box, "测试：开始录像", () -> {
            if (RecService.instance != null) RecService.instance.startRec();
            else Toast.makeText(this, "请先启动待命", Toast.LENGTH_SHORT).show();
        });
        add(box, "测试：停止保存", () -> {
            if (RecService.instance != null) RecService.instance.stopRec();
        });
        add(box, "测试：切换前/后摄像头", () -> {
            if (RecService.instance != null) RecService.instance.switchCamera();
            else Toast.makeText(this, "请先启动待命", Toast.LENGTH_SHORT).show();
        });
        add(box, "退出待命", () -> {
            stopService(new Intent(this, RecService.class));
            status.postDelayed(this::refresh, 500);
        });
        setContentView(box);
    }
    private void add(LinearLayout box, String text, Runnable r) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setOnClickListener(v -> r.run());
        box.addView(btn);
    }
}
