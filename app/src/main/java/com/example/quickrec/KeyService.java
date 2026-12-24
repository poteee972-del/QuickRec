package com.example.quickrec;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public class KeyService extends AccessibilityService {
    @Override protected boolean onKeyEvent(KeyEvent e) {
        RecService r = RecService.instance;
        if (e.getKeyCode() != KeyEvent.KEYCODE_VOLUME_UP || r == null) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN) r.down();
        else if (e.getAction() == KeyEvent.ACTION_UP) r.up();
        return true;
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
}
