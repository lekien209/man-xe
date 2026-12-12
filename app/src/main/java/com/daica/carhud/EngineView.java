package com.daica.carhud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextPaint;
import android.util.AttributeSet;

/**
 * Ô động cơ 4 xi-lanh thẳng hàng dựng 3D (cắt lớp): trục khuỷu quay, tay biên, piston lên xuống,
 * bugi đánh lửa và buồng đốt sáng theo thứ tự nổ 1-3-4-2. Hệ toạ độ 318x266.
 * Đây là hình minh hoạ, tốc độ quay chỉ ước tính theo tốc độ xe (app không đọc được vòng tua thật).
 */
public class EngineView extends AnimView {
    private static final float W = 318, H = 266;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF ov = new RectF();
    private final Matrix lm = new Matrix();

    private float speedKmh = 0;
    private double cyc = 0;           // góc chu trình 0..4π
    private long last = 0;

    // hình học (đơn vị thế giới)
    private static final float CR = 0.28f, ROD = 0.85f, BORE = 0.36f;
    private static final float[] XS = {-1.5f, -0.5f, 0.5f, 1.5f};
    private static final double[] OFF = {0, Math.PI, Math.PI, 0};
    private static final double[] FIRE = {0, 3 * Math.PI, Math.PI, 2 * Math.PI}; // xi-lanh 1,2,3,4 nổ ở góc này

    // camera
    private float cosY, sinY, cosP, sinP, sc = 50, cx = W / 2 + 2, cy = 196;
    private final float[] q = new float[3], q2 = new float[3];

    // gradient thân trụ dựng sẵn (toạ độ -1..1), chỉ đổi ma trận khi vẽ
    private final LinearGradient gSteel, gPlug, gFire;

    public EngineView(Context c, AttributeSet a) {
        super(c, a);
        gSteel = sideGrad(0xB8BFCC);
        gPlug = sideGrad(0xD9D9D1);
        gFire = sideGrad(0xFF801A);
    }

    private static LinearGradient sideGrad(int rgb) {
        return new LinearGradient(-1, 0, 1, 0,
                new int[]{0xFF000000 | mul(rgb, 0.55f), 0xFF000000 | rgb, 0xFF000000 | mul(rgb, 0.45f)},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP);
    }

    private static int mul(int rgb, float k) {
        int r = (int) (((rgb >> 16) & 255) * k), g = (int) (((rgb >> 8) & 255) * k), b = (int) ((rgb & 255) * k);
        return (r << 16) | (g << 8) | b;
    }

    public void setSpeed(float kmh) {
        speedKmh = kmh;
    }

    /** Vòng tua ước tính để hiện số (không phải vòng tua thật). */
    private int rpm() {
        return speedKmh < 1 ? 800 : (int) Math.min(3500, 900 + speedKmh * 32);
    }

    private void pr(float x, float y, float z, float[] out) {
        float X = x * cosY - z * sinY, Z = x * sinY + z * cosY;
        out[0] = cx + sc * X;
        out[1] = cy - sc * (y * cosP - Z * sinP);
        out[2] = Z * cosP + y * sinP;
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        // quay chậm lại cho mắt theo kịp: ~0,45 vòng/giây khi nổ máy đứng yên, nhanh dần theo tốc độ
        float rps = Math.min(2.2f, 0.45f + speedKmh / 50f);
        cyc = (cyc + dt * rps * 2 * Math.PI) % (4 * Math.PI);

        boolean night = !Theme.day;
        float t = now / 1000f;
        double yaw = Math.toRadians(28 + 6 * Math.sin(t * 0.25)), pit = Math.toRadians(30);
        cosY = (float) Math.cos(yaw); sinY = (float) Math.sin(yaw);
        cosP = (float) Math.cos(pit); sinP = (float) Math.sin(pit);

        c.save();
        c.scale(getWidth() / W, getHeight() / H);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Theme.panel());
        c.drawRect(0, 0, W, H, p);

        int edge = night ? 0xFFFFFFFF : 0xFF1A1F26;

        // bóng sàn
        pr(0, -0.45f, 0, q);
        c.save(); c.translate(q[0], q[1]); c.scale(130, 22);
        gp.setShader(new RadialGradient(0, 0, 1, new int[]{night ? 0x59000000 : 0x1F000000, 0}, null, Shader.TileMode.CLAMP));
        c.drawCircle(0, 0, 1, gp);
        c.restore();

        boxEdges(c, -2.1f, 2.1f, 0.3f, 1.55f, -0.52f, 0.52f, Theme.alpha(edge, 0.18f));

        // trục khuỷu
        pr(-2.3f, 0, 0, q); pr(2.3f, 0, 0, q2);
        line(c, q, q2, 7, 0xFF737A87); line(c, q, q2, 3, 0xFFB8BFCC);

        // xi-lanh xếp từ xa đến gần
        Integer[] order = {0, 1, 2, 3};
        final float[] dep = new float[4];
        for (int i = 0; i < 4; i++) { pr(XS[i], 0, 0, q); dep[i] = q[2]; }
        java.util.Arrays.sort(order, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) { return Float.compare(dep[a], dep[b]); }
        });

        int firing = -1;
        for (int oi = 0; oi < 4; oi++) {
            int i = order[oi];
            float x = XS[i];
            double ph = cyc + OFF[i];
            float py = (float) (CR * Math.cos(ph)), pz = (float) (CR * Math.sin(ph));
            float s = (float) (CR * Math.sin(ph));
            float yp = (float) (CR * Math.cos(ph) + Math.sqrt(ROD * ROD - s * s));

            // má khuỷu + chốt khuỷu
            for (float dx = -0.16f; dx <= 0.17f; dx += 0.32f) {
                pr(x + dx, 0, 0, q); pr(x + dx, py, pz, q2); line(c, q, q2, 7, 0xFF737A87);
            }
            pr(x - 0.16f, py, pz, q); pr(x + 0.16f, py, pz, q2); line(c, q, q2, 6, 0xFFB8BFCC);
            // tay biên
            pr(x, py, pz, q); pr(x, yp, 0, q2); line(c, q, q2, 6, 0xFF9CA2AD);
            // piston
            vcyl(c, x, yp - 0.16f, yp + 0.2f, BORE, gSteel, 0xFFD9DEE6, 1f);

            // buồng đốt sáng sau khi nổ, tắt dần trong kỳ nổ
            double k = ((cyc - FIRE[i]) % (4 * Math.PI) + 4 * Math.PI) % (4 * Math.PI);
            if (k < Math.PI * 0.9) {
                float in = (float) Math.pow(1 - k / (Math.PI * 0.9), 1.5);
                if (k < 0.6) firing = i;
                vcyl(c, x, yp + 0.2f, 1.55f, BORE * 0.98f, gFire, 0xFFFFCC59, 0.9f * in);
                pr(x, (yp + 1.75f) / 2, 0, q);
                gp.setShader(new RadialGradient(q[0], q[1], 40,
                        new int[]{Theme.alpha(0xFFFF9933, 0.55f * in), 0x00FF801A}, null, Shader.TileMode.CLAMP));
                c.drawCircle(q[0], q[1], 40, gp);
            }
            ghost(c, x, 0.55f, 1.55f, BORE + 0.02f, Theme.alpha(edge, 0.35f));
        }

        // nắp máy (trong suốt một phần để thấy buồng đốt)
        face(c, new float[][]{{-2.1f, 1.55f, 0.52f}, {2.1f, 1.55f, 0.52f}, {2.1f, 1.8f, 0.52f}, {-2.1f, 1.8f, 0.52f}}, 0x59474D59);
        face(c, new float[][]{{2.1f, 1.55f, 0.52f}, {2.1f, 1.55f, -0.52f}, {2.1f, 1.8f, -0.52f}, {2.1f, 1.8f, 0.52f}}, 0x99333842);
        face(c, new float[][]{{-2.1f, 1.8f, -0.52f}, {2.1f, 1.8f, -0.52f}, {2.1f, 1.8f, 0.52f}, {-2.1f, 1.8f, 0.52f}}, 0xCC6B7380);

        // bugi + tia lửa
        for (int oi = 0; oi < 4; oi++) {
            int i = order[oi];
            float x = XS[i];
            vcyl(c, x, 1.8f, 2.02f, 0.09f, gPlug, 0xFFF2F2EB, 1f);
            double k = ((cyc - FIRE[i] + 0.15) % (4 * Math.PI) + 4 * Math.PI) % (4 * Math.PI);
            if (k < 0.3) {
                pr(x, 2.1f, 0, q);
                gp.setShader(new RadialGradient(q[0], q[1], 18, new int[]{0xFFCCE6FF, 0x0099CCFF}, null, Shader.TileMode.CLAMP));
                c.drawCircle(q[0], q[1], 18, gp);
            }
        }
        boxEdges(c, -2.1f, 2.1f, 0.3f, 1.55f, -0.52f, 0.52f, Theme.alpha(edge, 0.25f));

        // chữ
        tp.setTextAlign(Paint.Align.LEFT);
        tp.setFakeBoldText(true); tp.setTextSize(15); tp.setColor(Theme.text());
        c.drawText("ĐỘNG CƠ", 18, 30, tp);
        tp.setFakeBoldText(false); tp.setTextSize(12); tp.setColor(Theme.sub());
        c.drawText("4 xi-lanh · nổ 1-3-4-2", 18, 48, tp);
        tp.setTextAlign(Paint.Align.RIGHT);
        tp.setFakeBoldText(true); tp.setTextSize(24); tp.setColor(Theme.text());
        String rp = String.format(java.util.Locale.US, "%,d", rpm()).replace(',', '.');
        c.drawText(rp, W - 52, 34, tp);
        tp.setFakeBoldText(false); tp.setTextSize(12); tp.setColor(Theme.sub());
        c.drawText("v/ph", W - 18, 34, tp);
        c.drawText("ước tính", W - 18, 50, tp);
        tp.setTextAlign(Paint.Align.LEFT);

        // đèn báo xi-lanh đang nổ
        for (int i = 0; i < 4; i++) {
            float x = W / 2 - 54 + i * 36, y = 252;
            boolean on = i == firing;
            p.setColor(on ? 0xFFFF9933 : Theme.alpha(Theme.sub(), 0.3f));
            c.drawCircle(x, y, on ? 5 : 4, p);
            tp.setTextSize(11); tp.setColor(on ? Theme.text() : Theme.sub());
            c.drawText(String.valueOf(i + 1), x + 9, y + 4, tp);
        }
        c.restore();
        next(33);
    }

    private void line(Canvas c, float[] a, float[] b, float w, int col) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(w);
        p.setColor(col);
        c.drawLine(a[0], a[1], b[0], b[1], p);
        p.setStyle(Paint.Style.FILL);
    }

    /** Trụ đứng (trục dọc) tâm (x, 0): thân có gradient, mặt trên phẳng. */
    private void vcyl(Canvas c, float x, float y0, float y1, float R, LinearGradient side, int top, float alpha) {
        if (alpha <= 0.01f) return;
        pr(x, y0, 0, q); pr(x, y1, 0, q2);
        float rx = R * sc, ry = R * sc * sinP;
        path.reset();
        ov.set(q[0] - rx, q[1] - ry, q[0] + rx, q[1] + ry);
        path.arcTo(ov, 0, 180, true);
        path.lineTo(q2[0] - rx, q2[1]);
        ov.set(q2[0] - rx, q2[1] - ry, q2[0] + rx, q2[1] + ry);
        path.arcTo(ov, 180, 180, false);
        path.close();
        lm.setScale(rx, 1); lm.postTranslate(q[0], 0);
        side.setLocalMatrix(lm);
        gp.setShader(side);
        gp.setAlpha((int) (255 * alpha));
        c.drawPath(path, gp);
        gp.setAlpha(255);
        gp.setShader(null);
        p.setColor(Theme.alpha(top, alpha));
        c.drawOval(ov, p);
    }

    /** Ống xi-lanh trong suốt: chỉ vẽ viền. */
    private void ghost(Canvas c, float x, float y0, float y1, float R, int col) {
        pr(x, y0, 0, q); pr(x, y1, 0, q2);
        float rx = R * sc, ry = R * sc * sinP;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1); p.setColor(col);
        ov.set(q[0] - rx, q[1] - ry, q[0] + rx, q[1] + ry); c.drawOval(ov, p);
        ov.set(q2[0] - rx, q2[1] - ry, q2[0] + rx, q2[1] + ry); c.drawOval(ov, p);
        c.drawLine(q[0] - rx, q[1], q2[0] - rx, q2[1], p);
        c.drawLine(q[0] + rx, q[1], q2[0] + rx, q2[1], p);
        p.setStyle(Paint.Style.FILL);
    }

    private final float[][] bv = new float[8][3];
    private static final int[][] BE = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};

    private void boxEdges(Canvas c, float x0, float x1, float y0, float y1, float z0, float z1, int col) {
        int n = 0;
        for (int a = 0; a < 2; a++) for (int b = 0; b < 2; b++) for (int d = 0; d < 2; d++)
            pr(a == 0 ? x0 : x1, b == 0 ? y0 : y1, d == 0 ? z0 : z1, bv[n++]);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1); p.setColor(col);
        for (int[] e : BE) c.drawLine(bv[e[0]][0], bv[e[0]][1], bv[e[1]][0], bv[e[1]][1], p);
        p.setStyle(Paint.Style.FILL);
    }

    private void face(Canvas c, float[][] pts, int col) {
        path.reset();
        for (int i = 0; i < pts.length; i++) {
            pr(pts[i][0], pts[i][1], pts[i][2], q);
            if (i == 0) path.moveTo(q[0], q[1]); else path.lineTo(q[0], q[1]);
        }
        path.close();
        p.setColor(col);
        c.drawPath(path, p);
    }
}
