package com.example.quickrec;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

public class MainActivity extends Activity {
    private TextView statusLine;
    private LinearLayout setupBox, debugBox;
    private Button mainToggle;

    private int c(String hex) { return Color.parseColor(hex); }

    private GradientDrawable pill(int bg, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(radiusDp * getResources().getDisplayMetrics().density);
        return d;
    }

    private Button bigButton(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setBackground(pill(bg, 28));
        b.setPadding(0, 36, 0, 36);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        b.setLayoutParams(lp);
        return b;
    }

    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(c("#ECEDEE"));
        b.setBackground(pill(c("#1F232B"), 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void refresh() {
        String on = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean access = on != null && on.contains(getPackageName() + "/");
        boolean running = RecService.instance != null;
        boolean ready = cam && mic && access;

        setupBox.setVisibility(ready ? View.GONE : View.VISIBLE);
        statusLine.setText(ready
                ? (running ? "正在待命，音量键已生效" : "设置已完成，可以开始待命")
                : "还差一步：请完成下面的初次设置");

        mainToggle.setText(running ? "停止待命" : "开始待命");
        mainToggle.setBackground(pill(running ? c("#A33B3B") : c("#3C4A5E"), 28));
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        refresh();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(28), dp(56), dp(28), dp(40));
        root.setBackgroundColor(c("#121417"));

        TextView title = new TextView(this);
        title.setText("随手拍");
        title.setTextSize(22);
        title.setTextColor(c("#ECEDEE"));
        root.addView(title);

        statusLine = new TextView(this);
        statusLine.setTextSize(14);
        statusLine.setTextColor(c("#9BA1A6"));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(6);
        statusLp.bottomMargin = dp(20);
        statusLine.setLayoutParams(statusLp);
        root.addView(statusLine);

        // ---- 初次设置（权限齐全后自动收起）----
        setupBox = new LinearLayout(this);
        setupBox.setOrientation(LinearLayout.VERTICAL);
        TextView setupTitle = new TextView(this);
        setupTitle.setText("初次设置");
        setupTitle.setTextSize(13);
        setupTitle.setTextColor(c("#9BA1A6"));
        setupBox.addView(setupTitle);
        Button grant = smallButton("授予相机 / 麦克风权限");
        grant.setOnClickListener(v -> requestPermissions(new String[]{
                Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
                "android.permission.POST_NOTIFICATIONS"}, 1));
        setupBox.addView(grant);
        Button accessBtn = smallButton("开启无障碍服务");
        accessBtn.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        setupBox.addView(accessBtn);
        root.addView(setupBox);

        // ---- 主开关 ----
        mainToggle = bigButton("开始待命", c("#3C4A5E"), Color.WHITE);
        mainToggle.setOnClickListener(v -> {
            if (RecService.instance != null) {
                stopService(new Intent(this, RecService.class));
                statusLine.postDelayed(this::refresh, 300);
                return;
            }
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "请先完成上面的初次设置", Toast.LENGTH_SHORT).show();
                return;
            }
            startForegroundService(new Intent(this, RecService.class));
            statusLine.postDelayed(this::refresh, 300);
        });
        root.addView(mainToggle);

        TextView howto = new TextView(this);
        howto.setTextSize(13);
        howto.setTextColor(c("#9BA1A6"));
        howto.setText("待命后，音量键不再调节音量：\n"
                + "单击音量+：切到/开始 后置\n"
                + "单击音量－：切到/开始 前置\n"
                + "录像中双击音量+：停止保存\n"
                + "录像中双击音量－：开/关闪光灯\n"
                + "（切换前/后摄像头会分成两段文件保存）");
        LinearLayout.LayoutParams howtoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        howtoLp.topMargin = dp(24);
        howto.setLayoutParams(howtoLp);
        root.addView(howto);

        // ---- 调试/测试按钮，默认收起 ----
        TextView debugToggle = new TextView(this);
        debugToggle.setText("显示测试按钮");
        debugToggle.setTextSize(12);
        debugToggle.setTextColor(c("#6B7280"));
        LinearLayout.LayoutParams debugToggleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        debugToggleLp.topMargin = dp(40);
        debugToggle.setLayoutParams(debugToggleLp);
        root.addView(debugToggle);

        debugBox = new LinearLayout(this);
        debugBox.setOrientation(LinearLayout.VERTICAL);
        debugBox.setVisibility(View.GONE);
        Button testBack = smallButton("测试：后置录像");
        testBack.setOnClickListener(v -> {
            if (RecService.instance != null) RecService.instance.goToCamera(false);
            else Toast.makeText(this, "请先开始待命", Toast.LENGTH_SHORT).show();
        });
        debugBox.addView(testBack);
        Button testFront = smallButton("测试：前置录像");
        testFront.setOnClickListener(v -> {
            if (RecService.instance != null) RecService.instance.goToCamera(true);
            else Toast.makeText(this, "请先开始待命", Toast.LENGTH_SHORT).show();
        });
        debugBox.addView(testFront);
        Button testStop = smallButton("测试：停止保存");
        testStop.setOnClickListener(v -> {
            if (RecService.instance != null) RecService.instance.stopRec();
        });
        debugBox.addView(testStop);
        root.addView(debugBox);

        debugToggle.setOnClickListener(v -> {
            boolean show = debugBox.getVisibility() != View.VISIBLE;
            debugBox.setVisibility(show ? View.VISIBLE : View.GONE);
            debugToggle.setText(show ? "隐藏测试按钮" : "显示测试按钮");
        });

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }
}
