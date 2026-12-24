package com.example.quickrec;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public class KeyService extends AccessibilityService {
    @Override protected boolean onKeyEvent(KeyEvent e) {
        RecService r = RecService.instance;
        int key = e.getKeyCode();
        boolean up = key == KeyEvent.KEYCODE_VOLUME_UP;
        boolean down = key == KeyEvent.KEYCODE_VOLUME_DOWN && r != null && r.recording();
        if (r == null || !(up || down)) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            if (up) r.volumeUp(); else r.volumeDown();
        }
        return true;
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
}
