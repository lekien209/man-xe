package com.daica.carhud;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextPaint;
import android.util.AttributeSet;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;

/**
 * Ô động cơ 4 xi-lanh: chuỗi 30 ảnh kết xuất 3D (Blender) cho một vòng trục khuỷu, trong assets/engine.
 * App vẽ thêm lửa buồng đốt và tia bugi theo thứ tự nổ 1-3-4-2. Hệ toạ độ 318x266.
 * Tốc độ quay chỉ ước tính theo tốc độ xe (app không đọc được vòng tua thật).
 */
public class EngineView extends AnimView {
    private static final float W = 318, H = 266;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();

    private Bitmap[] frames;
    private float[][][] chambers; // [khung][xi-lanh] = {x, y, bán kính} theo toạ độ ảnh
    private float[][] plugs;      // [xi-lanh] = {x, y}
    private int imgW = 420, imgH = 300;
    private boolean tried = false;

    private float speedKmh = 0;
    private double cyc = 0; // góc chu trình 0..4π (2 vòng trục khuỷu = 1 chu trình 4 kỳ)
    private long last = 0;
    // 60 hình/giây; nếu màn không kịp (khung trung bình > 22 ms) thì tự lùi về 30
    private long frameMs = 16;
    private float avgDt = 16;
    private static final double[] FIRE = {0, 3 * Math.PI, Math.PI, 2 * Math.PI}; // xi-lanh 1,2,3,4 nổ ở góc này

    public EngineView(Context c, AttributeSet a) { super(c, a); }

    public void setSpeed(float kmh) { speedKmh = kmh; }

    private int rpm() { return speedKmh < 1 ? 800 : (int) Math.min(3500, 900 + speedKmh * 32); }

    private void load() {
        if (tried) return;
        tried = true;
        try {
            InputStream in = getContext().getAssets().open("engine/meta.json");
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int r;
            while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
            in.close();
            JSONObject m = new JSONObject(bo.toString("UTF-8"));
            imgW = m.getInt("w"); imgH = m.getInt("h");
            int nf = m.getInt("frames");
            JSONArray ch = m.getJSONArray("chambers"), pl = m.getJSONArray("plugs");
            chambers = new float[nf][4][3];
            for (int f = 0; f < nf; f++) for (int i = 0; i < 4; i++) for (int k = 0; k < 3; k++)
                chambers[f][i][k] = (float) ch.getJSONArray(f).getJSONArray(i).getDouble(k);
            plugs = new float[4][2];
            for (int i = 0; i < 4; i++) for (int k = 0; k < 2; k++) plugs[i][k] = (float) pl.getJSONArray(i).getDouble(k);
            Bitmap[] fr = new Bitmap[nf];
            for (int f = 0; f < nf; f++) {
                InputStream fi = getContext().getAssets().open(String.format(java.util.Locale.US, "engine/e%02d.webp", f));
                fr[f] = BitmapFactory.decodeStream(fi);
                fi.close();
            }
            frames = fr;
        } catch (Exception e) {
            frames = null;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        load();
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        if (dt > 0) {
            avgDt = avgDt * 0.95f + dt * 1000f * 0.05f;
            if (frameMs == 16 && avgDt > 22) frameMs = 33;
        }
        // quay chậm cho mắt theo kịp: ~0,5 vòng/giây khi nổ máy đứng yên, nhanh dần theo tốc độ
        float rps = Math.min(2.2f, 0.5f + speedKmh / 50f);
        cyc = (cyc + dt * rps * 2 * Math.PI) % (4 * Math.PI);

        c.save();
        c.scale(getWidth() / W, getHeight() / H);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Theme.panel());
        c.drawRect(0, 0, W, H, p);

        int firing = -1;
        if (frames != null) {
            int nf = frames.length;
            double rev = (cyc % (2 * Math.PI)) / (2 * Math.PI);
            int f = Math.min(nf - 1, (int) (rev * nf));
            float top = 52, bot = 244;
            float s = Math.min(W / imgW, (bot - top) / imgH);
            float w = imgW * s, h = imgH * s;
            float ox = (W - w) / 2, oy = top + (bot - top - h) / 2;

            gp.setShader(new RadialGradient(0, 0, 1, new int[]{Theme.day ? 0x1F000000 : 0x66000000, 0}, null, Shader.TileMode.CLAMP));
            c.save(); c.translate(W / 2, oy + h * 0.9f); c.scale(w * 0.48f, 14); c.drawCircle(0, 0, 1, gp); c.restore();

            dst.set(ox, oy, ox + w, oy + h);
            c.drawBitmap(frames[f], null, dst, bp);

            for (int i = 0; i < 4; i++) {
                double k = ((cyc - FIRE[i]) % (4 * Math.PI) + 4 * Math.PI) % (4 * Math.PI);
                if (k < Math.PI * 0.85) {
                    float in = (float) Math.pow(1 - k / (Math.PI * 0.85), 1.4);
                    if (k < 0.6) firing = i;
                    float[] q = chambers[f][i];
                    float x = ox + q[0] * s, y = oy + q[1] * s, rad = Math.max(10, q[2] * s * 1.25f);
                    gp.setShader(new RadialGradient(x, y, rad,
                            new int[]{Theme.alpha(0xFFFFE9A8, 0.95f * in), Theme.alpha(0xFFFF8A1F, 0.75f * in), 0x00FF5A00},
                            new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
                    c.drawCircle(x, y, rad, gp);
                }
                double ks = ((cyc - FIRE[i] + 0.15) % (4 * Math.PI) + 4 * Math.PI) % (4 * Math.PI);
                if (ks < 0.3) {
                    float x = ox + plugs[i][0] * s, y = oy + plugs[i][1] * s;
                    gp.setShader(new RadialGradient(x, y, 16, new int[]{0xFFE6F2FF, 0x0099CCFF}, null, Shader.TileMode.CLAMP));
                    c.drawCircle(x, y, 16, gp);
                }
            }
            gp.setShader(null);
        }

        tp.setTextAlign(Paint.Align.LEFT);
        tp.setFakeBoldText(true); tp.setTextSize(15); tp.setColor(Theme.text());
        c.drawText("ĐỘNG CƠ", 18, 30, tp);
        tp.setFakeBoldText(false); tp.setTextSize(12); tp.setColor(Theme.sub());
        c.drawText("4 xi-lanh · nổ 1-3-4-2", 18, 48, tp);
        tp.setTextAlign(Paint.Align.RIGHT);
        tp.setFakeBoldText(true); tp.setTextSize(24); tp.setColor(Theme.text());
        c.drawText(String.format(java.util.Locale.US, "%,d", rpm()).replace(',', '.'), W - 52, 34, tp);
        tp.setFakeBoldText(false); tp.setTextSize(12); tp.setColor(Theme.sub());
        c.drawText("v/ph", W - 18, 34, tp);
        c.drawText("ước tính", W - 18, 50, tp);
        tp.setTextAlign(Paint.Align.LEFT);

        for (int i = 0; i < 4; i++) {
            float x = W / 2 - 54 + i * 36, y = 254;
            boolean on = i == firing;
            p.setColor(on ? 0xFFFF9933 : Theme.alpha(Theme.sub(), 0.3f));
            c.drawCircle(x, y, on ? 5 : 4, p);
            tp.setTextSize(11); tp.setColor(on ? Theme.text() : Theme.sub());
            c.drawText(String.valueOf(i + 1), x + 9, y + 4, tp);
        }
        c.restore();
        // riêng ô động cơ bám nhịp màn hình (60 hình/giây), các ô khác vẫn theo nhịp chung 30
        if (frameMs == 16 && AnimView.running && getVisibility() == VISIBLE) postInvalidateOnAnimation();
        else next(33);
    }
}
