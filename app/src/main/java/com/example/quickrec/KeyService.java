package com.example.quickrec;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public class KeyService extends AccessibilityService {
    @Override protected boolean onKeyEvent(KeyEvent e) {
        RecService r = RecService.instance;
        if (r == null) return false;
        int key = e.getKeyCode();
        boolean up = key == KeyEvent.KEYCODE_VOLUME_UP;
        boolean down = key == KeyEvent.KEYCODE_VOLUME_DOWN;
        if (!up && !down) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) {
                if (up) r.onVolUpDown(); else r.onVolDown();
            }
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            if (up) r.onVolUpUp(); else r.onVolDownUp();
        }
        return true;
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
}
