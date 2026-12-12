package com.daica.carhud;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.view.TextureView;

/** Phát trực tiếp cam (cam 360 nếu màn đưa ra như một camera của Android) vào ô bản đồ. */
@SuppressWarnings("deprecation")
public class CamView extends TextureView implements TextureView.SurfaceTextureListener {
    public interface Listener { void onCamError(int id, String why); }

    public Listener listener;
    private Camera cam;
    private int wantId = -1;
    private boolean wantOn = false;

    public CamView(Context c) {
        super(c);
        setSurfaceTextureListener(this);
    }

    public static int count() {
        try { return Camera.getNumberOfCameras(); } catch (Throwable t) { return 0; }
    }

    /** Bật phát cam số id (nếu bề mặt vẽ chưa sẵn sàng thì sẽ mở ngay khi sẵn sàng). */
    public void start(int id) {
        wantId = id;
        wantOn = true;
        if (isAvailable()) open();
    }

    public void stop() {
        wantOn = false;
        release();
    }

    private void open() {
        release();
        SurfaceTexture st = getSurfaceTexture();
        if (!wantOn || st == null || wantId < 0) return;
        try {
            cam = Camera.open(wantId);
            Camera.Parameters p = cam.getParameters();
            // chọn khung hình lớn nhất không vượt 1280x720 để đỡ giật
            Camera.Size best = null;
            for (Camera.Size z : p.getSupportedPreviewSizes()) {
                if (z.width > 1280 || z.height > 720) continue;
                if (best == null || z.width * z.height > best.width * best.height) best = z;
            }
            if (best != null) p.setPreviewSize(best.width, best.height);
            cam.setParameters(p);
            cam.setPreviewTexture(st);
            cam.startPreview();
        } catch (Throwable e) {
            release();
            if (listener != null) listener.onCamError(wantId, String.valueOf(e.getMessage()));
        }
    }

    private void release() {
        if (cam != null) {
            try { cam.stopPreview(); } catch (Throwable ignored) {}
            try { cam.release(); } catch (Throwable ignored) {}
            cam = null;
        }
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { if (wantOn) open(); }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { release(); return true; }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
}
