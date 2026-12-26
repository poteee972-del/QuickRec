package com.example.quickrec;

import android.app.*;
import android.content.*;
import android.hardware.camera2.*;
import android.media.CamcorderProfile;
import android.media.MediaCodecInfo;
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
    private boolean busy, started, torch, hasFlash;
    private boolean useFront; // 当前（或即将开始的）这段录像用前置还是后置

    private android.media.session.MediaSession media;
    private android.media.AudioTrack silence;
    private PowerManager.WakeLock standby;

    // 两个键的按下/松开状态，用来在物理按住时去掉系统自动重复触发的事件
    private boolean upHeld, downHeld;
    // 每个键各自记录"上一次单击完成的时间"，用来判断下一次按下是否构成双击
    private long upLastClick, downLastClick;
    private static final long DOUBLE_WINDOW = 400; // 两次点击之间小于这个毫秒数才算双击
    private final Runnable upSingleAction = this::doVolUpSingle;
    private final Runnable downSingleAction = this::doVolDownSingle;

    boolean recording() { return busy; }

    void onVolUpDown() {
        if (upHeld) return;
        upHeld = true;
    }

    void onVolUpUp() {
        if (!upHeld) return;
        upHeld = false;
        if (!busy) { // 未在录像时，双击毫无意义，直接秒开，不必等待
            h.removeCallbacks(upSingleAction);
            doVolUpSingle();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - upLastClick < DOUBLE_WINDOW) {
            h.removeCallbacks(upSingleAction);
            upLastClick = 0;
            doVolUpDouble();
        } else {
            upLastClick = now;
            h.postDelayed(upSingleAction, DOUBLE_WINDOW);
        }
    }

    void onVolDown() {
        if (downHeld) return;
        downHeld = true;
    }

    void onVolDownUp() {
        if (!downHeld) return;
        downHeld = false;
        if (!busy) {
            h.removeCallbacks(downSingleAction);
            doVolDownSingle();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - downLastClick < DOUBLE_WINDOW) {
            h.removeCallbacks(downSingleAction);
            downLastClick = 0;
            doVolDownDouble();
        } else {
            downLastClick = now;
            h.postDelayed(downSingleAction, DOUBLE_WINDOW);
        }
    }

    // 音量+ 单击：确保正在用后置录像（如果正在用前置，先保存那一段，再自动开始后置这一段）
    private void doVolUpSingle() { goToCamera(false); }
    // 音量+ 双击：停止并保存
    private void doVolUpDouble() { if (busy) stopRec(); }
    // 音量－ 单击：确保正在用前置录像（如果正在用后置，先保存那一段，再自动开始前置这一段）
    private void doVolDownSingle() { goToCamera(true); }
    // 音量－ 双击：开关闪光灯
    private void doVolDownDouble() { toggleTorch(); }

    void goToCamera(boolean front) {
        if (busy && useFront == front) return; // 已经是目标摄像头了，什么都不做
        useFront = front;
        if (busy) {
            stopRec(); // 内部会自动震动、保存当前这一段
            h.postDelayed(this::startRec, 350); // 稍等相机真正释放完，再开新的一段
        } else {
            startRec(); // startRec 成功时自己会震动一次
        }
    }

    private void listenScreenOff() {
        standby = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "quickrec:standby");
        standby.acquire();
        // 循环播放静音，让系统把息屏时的音量键交给本应用；缓冲区只取系统允许的最小值，
        // 减少一点内存和音频处理开销（但常驻唤醒锁本身的电量成本无法再降）
        int minBuf = android.media.AudioTrack.getMinBufferSize(8000,
                android.media.AudioFormat.CHANNEL_OUT_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT);
        int size = Math.max(minBuf, 1600);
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
                if (direction > 0) {
                    if (!upHeld) onVolUpDown();
                } else if (direction < 0) {
                    if (!downHeld) onVolDown();
                } else {
                    if (upHeld) onVolUpUp();
                    if (downHeld) onVolDownUp();
                }
            }
        });
        media.setActive(true);
    }

    private void toast(String text) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show();
    }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("rec", "录像", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, note(standbyText()));
        lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "quickrec:rec");
        try { listenScreenOff(); } catch (Exception e) { toast("息屏监听启动失败：" + e); }
        instance = this;
        toast("已进入待命");
    }

    private String standbyText() {
        return "待命中：音量+后置 / 音量－前置";
    }

    private Notification note(String text) {
        return new Notification.Builder(this, "rec").setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("随手拍").setContentText(text).setOngoing(true).build();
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
            String camId = null;
            CameraCharacteristics chars = null;
            int desired = useFront ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == desired) { camId = id; chars = c; break; }
            }
            if (camId == null) {
                // 这台手机没有想要的那颗摄像头（比如没有前置），退回另一侧
                useFront = !useFront;
                desired = useFront ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
                for (String id : cm.getCameraIdList()) {
                    CameraCharacteristics c = cm.getCameraCharacteristics(id);
                    Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                    if (facing != null && facing == desired) { camId = id; chars = c; break; }
                }
            }
            if (camId == null) throw new Exception("没有可用摄像头");
            final CameraCharacteristics fchars = chars;
            final boolean frontNow = useFront;

            // 录制朝向：手机保持竖直拿着时，直接用传感器自身的朝向角度即可，
            // 前后摄像头各自的 SENSOR_ORIENTATION 已经把差异算在内了，不需要再额外做 180°/镜像换算
            Integer sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
            int rotation = sensorOrientation != null ? sensorOrientation : 90;
            Boolean flashAvail = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            hasFlash = !frontNow && flashAvail != null && flashAvail;

            // 自动选择这台手机该摄像头支持的最高画质档位（4K > 1080p > 720p），并据此提高码率
            int camIdInt = Integer.parseInt(camId);
            CamcorderProfile profile = null;
            for (int q : new int[]{CamcorderProfile.QUALITY_2160P, CamcorderProfile.QUALITY_1080P,
                    CamcorderProfile.QUALITY_720P, CamcorderProfile.QUALITY_480P}) {
                if (CamcorderProfile.hasProfile(camIdInt, q)) { profile = CamcorderProfile.get(camIdInt, q); break; }
            }
            int w = profile != null ? profile.videoFrameWidth : 1280;
            int vh = profile != null ? profile.videoFrameHeight : 720;
            int fps = profile != null ? profile.videoFrameRate : 30;
            int bitrate = Math.max(profile != null ? profile.videoBitRate : 8_000_000,
                    (int) (w * vh * fps * 0.28));

            rec = new MediaRecorder();
            rec.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            rec.setOutputFile(fd.getFileDescriptor());
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            rec.setVideoSize(w, vh);
            rec.setVideoFrameRate(fps);
            rec.setVideoEncodingBitRate(bitrate);
            rec.setAudioEncodingBitRate(192_000);
            rec.setAudioSamplingRate(48_000);
            rec.setOrientationHint(rotation);
            try {
                rec.setVideoEncodingProfileLevel(MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
                        MediaCodecInfo.CodecProfileLevel.AVCLevel51);
            } catch (Exception ignored) {}
            rec.prepare();
            Surface s = rec.getSurface();

            cm.openCamera(camId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    cam = d;
                    try {
                        req = d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        applyQuality(req, fchars);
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
                                    getSystemService(NotificationManager.class).notify(1,
                                            note(frontNow ? "● 正在录像（前置）" : "● 正在录像（后置）"));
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

    // 根据手机实际支持的能力，尽量把画质拉满：降噪、锐化、防抖都开到最高档；
    // 暗光下优先用夜景场景模式让传感器自动提升感光度/延长曝光，而不是手动瞎调参数
    private void applyQuality(CaptureRequest.Builder req, CameraCharacteristics chars) {
        if (chars == null) return;
        try {
            req.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            req.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO);

            // 持续自动对焦：镜头会一直自己找焦点，不需要手动点屏幕对焦
            int[] afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            if (has(afModes, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO))
                req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
            else if (has(afModes, CaptureRequest.CONTROL_AF_MODE_AUTO))
                req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO);

            int[] noise = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES);
            if (has(noise, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY))
                req.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY);

            int[] edge = chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES);
            if (has(edge, CaptureRequest.EDGE_MODE_HIGH_QUALITY))
                req.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY);

            int[] ois = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
            if (has(ois, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
                req.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
            } else {
                int[] vs = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
                if (has(vs, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON))
                    req.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON);
            }

            int[] scenes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES);
            if (has(scenes, CaptureRequest.CONTROL_SCENE_MODE_NIGHT)) {
                req.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_USE_SCENE_MODE);
                req.set(CaptureRequest.CONTROL_SCENE_MODE, CaptureRequest.CONTROL_SCENE_MODE_NIGHT);
            }
        } catch (Exception ignored) {}
    }

    private boolean has(int[] arr, int v) {
        if (arr == null) return false;
        for (int x : arr) if (x == v) return true;
        return false;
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
        getSystemService(NotificationManager.class).notify(1, note(standbyText()));
    }

    private void toggleTorch() {
        if (!started) return;
        if (!hasFlash) {
            buzz(new long[]{0, 350}); // 当前摄像头没有闪光灯（比如正用前置），提示不支持
            return;
        }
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
        if (media != null) media.release();
        if (silence != null) silence.release();
        if (standby != null && standby.isHeld()) standby.release();
        instance = null;
        super.onDestroy();
    }
}
