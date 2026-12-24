package com.example.quickrec;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public class KeyService extends AccessibilityService {
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean longDone;
    private final Runnable longPress = () -> {
        longDone = true;
        if (RecService.instance != null) RecService.instance.stopRec();
    };

    @Override protected boolean onKeyEvent(KeyEvent e) {
        if (e.getKeyCode() != KeyEvent.KEYCODE_VOLUME_UP || RecService.instance == null) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            longDone = false;
            h.postDelayed(longPress, 800);
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            h.removeCallbacks(longPress);
            if (!longDone && RecService.instance != null) RecService.instance.startRec();
        }
        return true;
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
}
