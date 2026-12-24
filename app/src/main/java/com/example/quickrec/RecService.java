package com.example.quickrec;

import android.app.*;
import android.content.*;
import android.hardware.camera2.*;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.Surface;
import java.util.Collections;

public class RecService extends Service {
    static RecService instance;
    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaRecorder rec;
    private CameraDevice cam;
    private CameraCaptureSession session;
    private CaptureRequest.Builder req;
    private ParcelFileDescriptor fd;
    private Uri uri;
    private PowerManager.WakeLock lock;
    private boolean busy, started, torch;
    private long lastPower;
    private android.media.session.MediaSession media;
    private android.media.AudioTrack silence;
    private PowerManager.WakeLock standby;
    private boolean pressed;
    private long lastUp, lastDown;

    boolean recording() { return busy; }

    void volumeUp() {
        long now = SystemClock.elapsedRealtime();
        if (!busy) { lastUp = 0; startRec(); }
        else if (now - lastUp < 700) { lastUp = 0; stopRec(); }
        else lastUp = now;
    }

    void volumeDown() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastDown < 700) { lastDown = 0; toggleTorch(); }
        else lastDown = now;
    }

    private void listenScreenOff() {
        standby = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "quickrec:standby");
        standby.acquire();
        // 循环播放静音，让系统把息屏时的音量键交给本应用
        int size = 8000 * 2;
        silence = new android.media.AudioTrack(android.media.AudioManager.STREAM_MUSIC, 8000,
                android.media.AudioFormat.CHANNEL_OUT_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT,
                size, android.media.AudioTrack.MODE_STATIC);
        silence.write(new byte[size], 0, size);
        silence.setLoopPoints(0, size / 2, -1);
        silence.play();
        media = new android.media.session.MediaSession(this, "quickrec");
        media.setCallback(new android.media.session.MediaSession.Callback() {}, h);
        media.setPlaybackState(new android.media.session.PlaybackState.Builder()
                .setState(android.media.session.PlaybackState.STATE_PLAYING, 0, 1f).build());
        media.setPlaybackToRemote(new android.media.VolumeProvider(
                android.media.VolumeProvider.VOLUME_CONTROL_RELATIVE, 100, 50) {
            @Override public void onAdjustVolume(int direction) {
                if (direction == 0) { pressed = false; return; }
                if (pressed) return;
                pressed = true;
                if (direction > 0) volumeUp();
                else if (busy) volumeDown();
                else getSystemService(android.media.AudioManager.class).adjustStreamVolume(
                        android.media.AudioManager.STREAM_MUSIC, direction, 0);
            }
        });
        media.setActive(true);
    }

    private void toast(String text) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show();
    }

    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            long now = SystemClock.elapsedRealtime();
            if (now - lastPower < 2000) { toggleTorch(); lastPower = 0; }
            else lastPower = now;
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("rec", "录像", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, note("待命中：短按音量+开始录像"));
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(power, f);
        lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "quickrec:rec");
        try {
            listenScreenOff();
        } catch (Exception e) { toast("息屏监听启动失败：" + e); }
        instance = this;
        toast("已进入待命");
    }

    private Notification note(String text) {
        return new Notification.Builder(this, "rec").setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("QuickRec").setContentText(text).setOngoing(true).build();
    }

    void startRec() {
        if (busy) return;
        busy = true;
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Video.Media.DISPLAY_NAME, "REC_" + System.currentTimeMillis() + ".mp4");
            v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            v.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/QuickRec");
            v.put(MediaStore.Video.Media.IS_PENDING, 1);
            uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
            fd = getContentResolver().openFileDescriptor(uri, "rw");

            CameraManager cm = getSystemService(CameraManager.class);
            String back = null;
            int rotation = 90;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                if (c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                    back = id;
                    rotation = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    break;
                }
            }
            rec = new MediaRecorder();
            rec.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            rec.setOutputFile(fd.getFileDescriptor());
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            rec.setVideoSize(1280, 720);
            rec.setVideoFrameRate(30);
            rec.setVideoEncodingBitRate(8_000_000);
            rec.setAudioEncodingBitRate(128_000);
            rec.setAudioSamplingRate(44100);
            rec.setOrientationHint(rotation);
            rec.prepare();
            Surface s = rec.getSurface();

            cm.openCamera(back, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    cam = d;
                    try {
                        req = d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        req.addTarget(s);
                        d.createCaptureSession(Collections.singletonList(s), new CameraCaptureSession.StateCallback() {
                            @Override public void onConfigured(CameraCaptureSession cs) {
                                session = cs;
                                try {
                                    cs.setRepeatingRequest(req.build(), null, h);
                                    rec.start();
                                    started = true;
                                    lock.acquire();
                                    buzz(new long[]{0, 120});
                                    getSystemService(NotificationManager.class).notify(1, note("● 正在录像"));
                                } catch (Exception e) { fail(e); }
                            }
                            @Override public void onConfigureFailed(CameraCaptureSession cs) { fail(new Exception("相机配置失败")); }
                        }, h);
                    } catch (Exception e) { fail(e); }
                }
                @Override public void onDisconnected(CameraDevice d) { stopRec(); }
                @Override public void onError(CameraDevice d, int error) { fail(new Exception("相机错误 " + error)); }
            }, h);
        } catch (Exception e) { fail(e); }
    }

    private void fail(Exception e) {
        toast("录像失败：" + e);
        stopRec();
        buzz(new long[]{0, 600});
    }

    void stopRec() {
        if (!busy) return;
        boolean saved = false;
        if (started) try { rec.stop(); saved = true; } catch (Exception ignored) {}
        if (session != null) session.close();
        if (cam != null) cam.close();
        if (rec != null) rec.release();
        try { if (fd != null) fd.close(); } catch (Exception ignored) {}
        if (uri != null) {
            if (saved) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Video.Media.IS_PENDING, 0);
                getContentResolver().update(uri, v, null, null);
                buzz(new long[]{0, 100, 150, 100});
            } else getContentResolver().delete(uri, null, null);
        }
        if (lock.isHeld()) lock.release();
        session = null; cam = null; rec = null; fd = null; uri = null;
        busy = started = torch = false;
        getSystemService(NotificationManager.class).notify(1, note("待命中：短按音量+开始录像"));
    }

    private void toggleTorch() {
        if (!started) return;
        torch = !torch;
        buzz(new long[]{0, 40});
        try {
            req.set(CaptureRequest.FLASH_MODE, torch ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
            session.setRepeatingRequest(req.build(), null, h);
        } catch (Exception ignored) {}
    }

    private void buzz(long[] pattern) {
        getSystemService(Vibrator.class).vibrate(VibrationEffect.createWaveform(pattern, -1),
                new android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ALARM).build());
    }

    @Override public int onStartCommand(Intent i, int flags, int id) { return START_NOT_STICKY; }
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onDestroy() {
        stopRec();
        unregisterReceiver(power);
        if (media != null) media.release();
        if (silence != null) silence.release();
        if (standby != null && standby.isHeld()) standby.release();
        instance = null;
        super.onDestroy();
    }
}
