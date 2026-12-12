package com.daica.carhud;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;

/**
 * Khung giữa: đường, cây, cỏ, xe con bọ, 4 ô áp suất lốp.
 * Vẽ trong hệ toạ độ thiết kế 320x404, co giãn theo kích thước view. Tối đa ~30 khung hình/giây.
 */
public class CarSceneView extends AnimView {
    public static class Tire {
        public float bar = Float.NaN;
        public int temp = Integer.MIN_VALUE;
        public boolean lowBatt, noSignal, leak;
        public long lastUpdate;
    }

    public final Tire[] tires = {new Tire(), new Tire(), new Tire(), new Tire()}; // TT, TP, ST, SP
    public static final String[] TIRE_NAMES = {"Trước trái", "Trước phải", "Sau trái", "Sau phải"};
    public float threshold = 2.0f;
    public float ideal = 2.4f;
    /** 0 = bảng áp suất lốp (xe nhìn chéo), 1 = cảnh đường chạy. */
    public int style = 0;

    private float speedKmh = 0;
    private boolean braking = false;

    private static final float W = 320, H = 404;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    private final Path road = new Path(), vergeL = new Path(), vergeR = new Path(), verge2L = new Path(), verge2R = new Path();
    private final Path[] beams = new Path[3];
    private final Path pBody, pLower, pRoofHl, pWin1, pWin2, pMirror, pHead, pGrille, pTail;
    private final Path hood, body, bodyShade, roof, finL, finR, finShL, finShR, pineA, pineB, pineC, pineAL, pineBL, pineCL, grass1, grass2, grass3;

    // cây/cỏ vẽ sẵn thành ảnh (tránh GPU vẽ lại Path ở mọi tỉ lệ -> rất giật trên Mali)
    private static final float SK = 3f;
    private static final float[][] SPR_BOX = {{-26, -66, 26, 6}, {-20, -66, 20, 6}, {-12, -16, 12, 2}};
    private final Bitmap[] spr = new Bitmap[3];
    private int sprDay = -1;
    private final Paint bp = new Paint(Paint.FILTER_BITMAP_FLAG);

    // ảnh xe thật (render i10 2020, nền trong suốt, đầu xe quay sang trái): app/src/main/assets/car_i10.png
    private Bitmap carImg;
    private boolean carImgTried = false;
    private final RectF carDst = new RectF();
    private final Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG); // vệt sáng đèn ban đêm
    private static final LightingColorFilter NIGHT_DIM = new LightingColorFilter(0xFFAEB2BE, 0x080808); // ban đêm xe tối đi cho đèn nổi
    // bánh xe quay: ảnh đĩa bánh (đã "trải phẳng" từ ảnh xe) vẽ lại lên đúng elip bánh trong ảnh
    private Bitmap wheelImg;
    private static final float WR = 96;
    private final Matrix wm = new Matrix();
    private float wheelAng = 0;
    private long wheelLast = 0;
    // tâm + hai nửa đường kính liên hợp (toạ độ ảnh car_i10.png): {cx, cy, ex.x, ex.y, ey.x, ey.y}
    private static final float[] WHEEL_FRONT = {383.0f, 263.0f, 33.03f, 5.43f, 2.72f, 48.08f};
    private static final float[] WHEEL_REAR = {612.3f, 248.8f, 13.75f, 3.26f, 2.72f, 38.3f};

    private long lastFrame = 0;
    private float worldT = 0; // thời gian "đường chạy", tăng theo tốc độ
    private float bobT = 0;

    public CarSceneView(Context c, AttributeSet a) {
        super(c, a);
        tp.setTypeface(Typeface.DEFAULT);
        road.moveTo(132, 24); road.lineTo(188, 24); road.lineTo(312, 404); road.lineTo(8, 404); road.close();
        vergeL.moveTo(0, 24); vergeL.lineTo(132, 24); vergeL.lineTo(8, 404); vergeL.lineTo(0, 404); vergeL.close();
        vergeR.moveTo(188, 24); vergeR.lineTo(320, 24); vergeR.lineTo(320, 404); vergeR.lineTo(312, 404); vergeR.close();
        verge2L.moveTo(120, 24); verge2L.lineTo(132, 24); verge2L.lineTo(8, 404); verge2L.lineTo(-30, 404); verge2L.close();
        verge2R.moveTo(188, 24); verge2R.lineTo(200, 24); verge2R.lineTo(350, 404); verge2R.lineTo(312, 404); verge2R.close();
        beams[0] = poly(134, 184, 186, 184, 240, 30, 80, 30);
        beams[1] = poly(142, 184, 178, 184, 220, 36, 100, 36);
        beams[2] = poly(148, 184, 172, 184, 200, 46, 120, 46);

        pBody = SvgPath.parse("M50 266 Q46 246 58 238 L112 222 Q126 192 156 180 Q186 170 222 174 Q250 180 262 210 L276 222 Q284 232 284 262 L284 276 L50 280 Z");
        pLower = SvgPath.parse("M50 266 L284 262 L284 276 L50 280 Z");
        pRoofHl = SvgPath.parse("M126 200 Q146 176 190 172 Q232 172 248 198 Q200 186 126 200 Z");
        pWin1 = SvgPath.parse("M122 214 Q138 190 160 184 L196 182 L198 214 Z");
        pWin2 = SvgPath.parse("M204 214 L202 182 Q232 182 246 214 Z");
        pMirror = SvgPath.parse("M120 218 L106 214 L106 224 L118 226 Z");
        pHead = SvgPath.parse("M52 244 Q60 236 80 234 L96 240 L80 248 Z");
        pGrille = SvgPath.parse("M50 266 L100 262 L100 274 L50 278 Z");
        pTail = SvgPath.parse("M272 226 L284 232 L284 246 L274 244 Z");
        hood = SvgPath.parse("M132 190 Q136 176 160 174 Q184 176 188 190 Q160 186 132 190 Z");
        body = SvgPath.parse("M110 292 Q104 204 160 180 Q216 204 210 292 Z");
        bodyShade = SvgPath.parse("M160 180 Q216 204 210 292 L160 292 Z");
        roof = SvgPath.parse("M126 218 Q130 188 160 182 Q190 188 194 218 Q160 209 126 218 Z");
        finL = SvgPath.parse("M88 300 Q82 262 106 248 Q126 242 134 268 L134 300 Z");
        finR = SvgPath.parse("M232 300 Q238 262 214 248 Q194 242 186 268 L186 300 Z");
        finShL = SvgPath.parse("M88 300 Q86 284 92 274 Q112 282 134 284 L134 300 Z");
        finShR = SvgPath.parse("M232 300 Q234 284 228 274 Q208 282 186 284 L186 300 Z");
        pineA = SvgPath.parse("M-17 -12 Q0 -6 17 -12 L4 -34 Q0 -37 -4 -34 Z");
        pineAL = SvgPath.parse("M-17 -12 Q-8 -9 0 -9 L0 -36 Q-2 -36 -4 -34 Z");
        pineB = SvgPath.parse("M-13 -28 Q0 -23 13 -28 L3 -48 Q0 -51 -3 -48 Z");
        pineBL = SvgPath.parse("M-13 -28 Q-6 -25 0 -25 L0 -50 Q-2 -50 -3 -48 Z");
        pineC = SvgPath.parse("M-9 -43 Q0 -39 9 -43 L2 -60 Q0 -63 -2 -60 Z");
        pineCL = SvgPath.parse("M-9 -43 Q-4 -41 0 -41 L0 -62 Q-1 -62 -2 -60 Z");
        grass1 = SvgPath.parse("M-7 0 Q-8 -6 -10 -9 Q-5 -6 -4 0 Z");
        grass2 = SvgPath.parse("M-4 0 Q-3 -9 -4 -14 Q0 -8 0 0 Z");
        grass3 = SvgPath.parse("M2 0 Q5 -5 9 -7 Q6 -3 6 0 Z");
    }

    private static Path poly(float... xy) {
        Path p = new Path();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        p.close();
        return p;
    }

    public void setSpeed(float kmh, boolean brake) {
        boolean wake = speedKmh <= 1 && kmh > 1;
        speedKmh = kmh;
        braking = brake;
        if (wake) invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (style == 0) { drawTpmsPanel(c); return; }
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        float k = Math.min(2.5f, speedKmh / 50f);
        worldT += dt * k;
        if (speedKmh > 2) bobT += dt;

        float sx = getWidth() / W, sy = getHeight() / H;
        float s = Math.min(sx, sy);
        c.save();
        c.translate((getWidth() - W * s) / 2f, 0);
        c.scale(s, sy);

        drawWorld(c);
        c.save();
        c.translate(0, 14);
        drawCar(c);
        c.restore();
        drawCards(c, now);
        c.restore();

        // xe đứng yên: giảm còn 4 khung/giây cho nhẹ máy
        next(speedKmh > 1 ? 33 : 250);
    }

    // ---------- cảnh nền ----------
    private void drawWorld(Canvas c) {
        boolean d = Theme.day;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Theme.ground()); c.drawRect(0, 0, W, H, p);
        p.setColor(Theme.sky()); c.drawRect(0, 0, W, 24, p);
        if (d) { p.setColor(0xFFFFD84A); c.drawCircle(282, 12, 6, p); p.setColor(0xD9FFFFFF); r.set(54, 7, 86, 17); c.drawOval(r, p); }
        else { p.setColor(0xFFF3E7C4); c.drawCircle(282, 12, 6, p); p.setColor(Theme.sky()); c.drawCircle(285, 10, 5, p); }
        p.setColor(Theme.verge()); c.drawPath(vergeL, p); c.drawPath(vergeR, p);
        p.setColor(Theme.verge2()); c.drawPath(verge2L, p); c.drawPath(verge2R, p);

        buildSprites();
        // cây: 4 mỗi bên, chu kỳ 2.6s; cỏ: 4 mỗi bên, chu kỳ 1.8s
        for (int i = 0; i < 4; i++) {
            drawMover(c, worldT / 2.6f + i * 0.25f, 112, 24, -60, 470, 0.12f, 1.9f, i % 2 == 0 ? 0 : 1);
            drawMover(c, worldT / 2.6f + i * 0.25f + 0.125f, 208, 24, 380, 470, 0.12f, 1.9f, i % 2 == 0 ? 1 : 0);
            drawMover(c, worldT / 1.8f + i * 0.25f, 127, 26, -8, 450, 0.1f, 1.8f, 2);
            drawMover(c, worldT / 1.8f + i * 0.25f + 0.125f, 193, 26, 328, 450, 0.1f, 1.8f, 2);
        }

        p.setColor(Theme.road()); c.drawPath(road, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setStrokeCap(Paint.Cap.BUTT);
        p.setColor(Theme.edge()); c.drawLine(132, 24, 8, 404, p); c.drawLine(188, 24, 312, 404, p);
        p.setColor(Theme.lane());
        float phase = (worldT * 88f) % 44f;
        dashed(c, 149, 24, 92, 404, phase);
        dashed(c, 171, 24, 228, 404, phase);
        p.setStyle(Paint.Style.FILL);

        if (!d) {
            int[] a = {6, 8, 9};
            for (int i = 0; i < 3; i++) { p.setColor(Theme.alpha(0xFFFFE2A8, a[i] / 255f)); c.drawPath(beams[i], p); }
            p.setColor(0x0FFFE2A8); r.set(120, 138, 200, 162); c.drawOval(r, p);
            p.setColor(0x0DFFE2A8); r.set(102, 102, 218, 134); c.drawOval(r, p);
            p.setColor(0x09FFE2A8); r.set(98, 65, 222, 95); c.drawOval(r, p);
        }
    }

    private void dashed(Canvas c, float x0, float y0, float x1, float y1, float phase) {
        float dx = x1 - x0, dy = y1 - y0, len = (float) Math.hypot(dx, dy);
        for (float o = -44 + phase; o < len; o += 44) {
            float a = Math.max(0, o), b = Math.min(len, o + 22);
            if (b <= a) continue;
            c.drawLine(x0 + dx * a / len, y0 + dy * a / len, x0 + dx * b / len, y0 + dy * b / len, p);
        }
    }

    private void buildSprites() {
        int d = Theme.day ? 1 : 0;
        if (sprDay == d && spr[0] != null) return;
        sprDay = d;
        for (int k = 0; k < 3; k++) {
            float[] b = SPR_BOX[k];
            int w = Math.round((b[2] - b[0]) * SK), h = Math.round((b[3] - b[1]) * SK);
            if (spr[k] == null) spr[k] = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            else spr[k].eraseColor(0);
            Canvas c = new Canvas(spr[k]);
            c.scale(SK, SK);
            c.translate(-b[0], -b[1]);
            if (k == 0) treeRound(c, 255); else if (k == 1) treePine(c, 255); else grassTuft(c, 255);
        }
    }

    private void drawMover(Canvas c, float t, float x0, float y0, float x1, float y1, float s0, float s1, int kind) {
        t = t - (float) Math.floor(t);
        float e = (float) Math.pow(t, 1.8);
        float x = x0 + (x1 - x0) * e, y = y0 + (y1 - y0) * e, s = s0 + (s1 - s0) * e;
        float[] b = SPR_BOX[kind];
        bp.setAlpha(t < 0.15f ? Math.round(255 * t / 0.15f) : 255);
        r.set(x + b[0] * s, y + b[1] * s, x + b[2] * s, y + b[3] * s);
        c.drawBitmap(spr[kind], null, r, bp);
    }

    private int tc(int night, int day, int alpha) {
        int col = Theme.day ? day : night;
        return (col & 0x00FFFFFF) | (alpha << 24);
    }

    private void treeRound(Canvas c, int a) {
        p.setColor((Math.round(0.3f * a) << 24)); r.set(-16, -4, 16, 4); c.drawOval(r, p);
        p.setColor(tc(0xFF5A3E2B, 0xFF8A6446, a)); r.set(-3, -20, 3, 0); c.drawRoundRect(r, 2, 2, p);
        p.setColor(tc(0xFF1F4A32, 0xFF3C8C5A, a)); c.drawCircle(0, -38, 18, p);
        p.setColor(tc(0xFF25583B, 0xFF46A066, a)); c.drawCircle(-11, -30, 12, p);
        p.setColor(tc(0xFF1B4029, 0xFF347A4E, a)); c.drawCircle(11, -29, 11, p);
        p.setColor(tc(0xFF2E6B45, 0xFF52B575, a)); c.drawCircle(-4, -46, 12, p);
        p.setColor(tc(0xFF296240, 0xFF4AA86C, a)); c.drawCircle(6, -42, 10, p);
        p.setColor(tc(0xFF3F8A57, 0xFF6CCB8A, a)); c.drawCircle(-9, -49, 6, p);
    }

    private void treePine(Canvas c, int a) {
        p.setColor((Math.round(0.3f * a) << 24)); r.set(-12, -3.5f, 12, 3.5f); c.drawOval(r, p);
        p.setColor(tc(0xFF5A3E2B, 0xFF8A6446, a)); r.set(-2.5f, -12, 2.5f, 0); c.drawRoundRect(r, 1.5f, 1.5f, p);
        p.setColor(tc(0xFF1A4A33, 0xFF33865A, a)); c.drawPath(pineA, p);
        p.setColor(tc(0xFF24603F, 0xFF44A06C, a)); c.drawPath(pineAL, p);
        p.setColor(tc(0xFF1F5539, 0xFF3A9264, a)); c.drawPath(pineB, p);
        p.setColor(tc(0xFF2C7049, 0xFF50B57A, a)); c.drawPath(pineBL, p);
        p.setColor(tc(0xFF246042, 0xFF42A06C, a)); c.drawPath(pineC, p);
        p.setColor(tc(0xFF378553, 0xFF62C48A, a)); c.drawPath(pineCL, p);
    }

    private void grassTuft(Canvas c, int a) {
        p.setColor(tc(0xFF2E6B45, 0xFF4E9E5A, a)); c.drawPath(grass1, p);
        p.setColor(tc(0xFF3A7F50, 0xFF5DB06A, a)); c.drawPath(grass2, p);
        p.setColor(tc(0xFF3F8A57, 0xFF68BB72, a)); c.drawPath(grass3, p);
    }

    // ---------- xe ----------
    private void drawCar(Canvas c) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x33000000); r.set(68, 294, 252, 330); c.drawOval(r, p);
        p.setColor(0x59000000); r.set(84, 299, 236, 321); c.drawOval(r, p);
        if (braking) {
            p.setColor(0x24FF3340); r.set(76, 319, 144, 337); c.drawOval(r, p); r.set(176, 319, 244, 337); c.drawOval(r, p);
        }
        // phát sáng đỏ quanh bánh khi lốp non
        int[][] wg = {{124, 220, 14, 12}, {196, 220, 14, 12}, {105, 296, 22, 20}, {215, 296, 22, 20}};
        boolean blink = (SystemClock.uptimeMillis() / 500) % 2 == 0;
        for (int i = 0; i < 4; i++) {
            if (isLow(i)) {
                p.setColor(blink ? 0x59FF4D57 : 0x26FF4D57);
                r.set(wg[i][0] - wg[i][2], wg[i][1] - wg[i][3], wg[i][0] + wg[i][2], wg[i][1] + wg[i][3]);
                c.drawOval(r, p);
            }
        }

        float bob = speedKmh > 2 ? (float) (Math.sin(bobT * 2 * Math.PI / 0.9) * 0.7 + 0.7) : 0;
        c.save();
        c.translate(0, bob);

        tire(c, 94, 274, 22, 34, 10, 99);
        tire(c, 204, 274, 22, 34, 10, 209);
        tire(c, 117, 212, 12, 20, 5, 117);
        tire(c, 191, 212, 12, 20, 5, 191);

        p.setStyle(Paint.Style.FILL);
        p.setColor(Theme.b1); c.drawPath(hood, p);
        p.setColor(Theme.b2); c.drawCircle(125, 212, 11, p); c.drawCircle(195, 212, 11, p);
        p.setColor(Theme.b1); c.drawPath(body, p);
        p.setColor(Theme.alpha(Theme.b2, 0.55f)); c.drawPath(bodyShade, p);
        p.setColor(Theme.b3); c.drawPath(roof, p);
        c.save(); c.rotate(-20, 146, 194); p.setColor(0x73FFFFFF); r.set(128, 188, 164, 200); c.drawOval(r, p); c.restore();
        p.setColor(0xFF11151B); r.set(135, 205, 185, 231); c.drawOval(r, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(0xB3C9D1DB); c.drawOval(r, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x4D000000);
        for (int i = 0; i < 3; i++) { r.set(148, 245 + i * 6, 172, 247.5f + i * 6); c.drawRoundRect(r, 1.2f, 1.2f, p); }
        p.setColor(0xFFEAEEF3); r.set(146, 268, 174, 279); c.drawRoundRect(r, 3, 3, p);
        p.setColor(Theme.b1); c.drawPath(finL, p); c.drawPath(finR, p);
        p.setColor(0x24000000); c.drawPath(finShL, p);
        p.setColor(0x33000000); c.drawPath(finShR, p);
        // đèn hậu
        p.setColor(braking ? 0xFFFF3340 : 0xFFB81E28);
        r.set(99, 254, 111, 274); c.drawOval(r, p); r.set(209, 254, 221, 274); c.drawOval(r, p);
        if (braking) {
            p.setColor(0x40FF3340); r.set(90, 244, 120, 284); c.drawOval(r, p); r.set(200, 244, 230, 284); c.drawOval(r, p);
        }
        // cản crôm
        p.setColor(0xFFC9D1DB); r.set(90, 288, 230, 296); c.drawRoundRect(r, 4, 4, p);
        p.setColor(0xB3FFFFFF); r.set(92, 289, 228, 291); c.drawRoundRect(r, 1, 1, p);
        p.setColor(0xFFAEB5BF); r.set(124, 283, 130, 299); c.drawRoundRect(r, 3, 3, p); r.set(190, 283, 196, 299); c.drawRoundRect(r, 3, 3, p);
        p.setColor(Theme.b2); c.drawCircle(104, 198, 5, p); c.drawCircle(216, 198, 5, p);
        c.restore();
    }

    private void tire(Canvas c, float x, float y, float w, float h, float rad, float tx) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF15181D);
        r.set(x, y, x + w, y + h);
        c.drawRoundRect(r, rad, rad, p);
        c.save();
        c.clipRect(x + 1, y + 2, x + w - 1, y + h - 2);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.6f); p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0xFF4A5260);
        float off = (worldT * 43.75f) % 7f;
        float cxm = x + w / 2f, half = Math.min(6, w / 2f - 1);
        for (float yy = y - 7 + off; yy < y + h + 7; yy += 7) {
            c.drawLine(cxm - half, yy, cxm, yy - 3, p);
            c.drawLine(cxm, yy - 3, cxm + half, yy, p);
        }
        c.restore();
        p.setStyle(Paint.Style.FILL);
    }

    // ---------- ô áp suất ----------
    private boolean isLow(int i) {
        Tire t = tires[i];
        return (!Float.isNaN(t.bar) && t.bar < threshold) || t.leak;
    }

    private void drawCards(Canvas c, long now) {
        float[][] pos = {{6, 140}, {230, 140}, {6, 326}, {230, 326}};
        boolean blink = (now / 500) % 2 == 0;
        String banner = null;
        for (int i = 0; i < 4; i++) {
            Tire t = tires[i];
            boolean low = isLow(i);
            if (low && banner == null) banner = TIRE_NAMES[i] + (t.leak ? " xì hơi" : " non hơi");
            float x = pos[i][0], y = pos[i][1];
            r.set(x, y, x + 84, y + 62);
            p.setStyle(Paint.Style.FILL);
            p.setColor(low ? Theme.cardLow() : Theme.card());
            c.drawRoundRect(r, 11, 11, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.4f);
            p.setColor(low ? (blink ? Theme.RED : Theme.alpha(Theme.RED, 0.3f)) : Theme.accent());
            c.drawRoundRect(r, 11, 11, p);
            p.setStyle(Paint.Style.FILL);

            // pin
            int bc = t.lowBatt ? Theme.RED : Theme.BATT;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.3f); p.setColor(bc);
            r.set(x + 60, y + 7, x + 76, y + 16); c.drawRoundRect(r, 2, 2, p);
            p.setStyle(Paint.Style.FILL);
            r.set(x + 76.5f, y + 9.5f, x + 78.5f, y + 13.5f); c.drawRect(r, p);
            r.set(x + 62, y + 9, x + 62 + (t.lowBatt ? 3.5f : 12), y + 14); c.drawRect(r, p);

            // áp suất
            tp.setTextSize(21); tp.setFakeBoldText(true);
            tp.setColor(low ? Theme.RED : Theme.text());
            String v = Float.isNaN(t.bar) ? "--" : String.format(java.util.Locale.US, "%.2f", t.bar).replace('.', ',');
            c.drawText(v, x + 8, y + 31, tp);
            float vw = tp.measureText(v);
            tp.setFakeBoldText(false); tp.setTextSize(14); tp.setColor(Theme.sub());
            c.drawText("bar", x + 10 + vw, y + 31, tp);

            // nhiệt kế
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.2f); p.setColor(Theme.sub());
            r.set(x + 10, y + 38, x + 14.5f, y + 50); c.drawRoundRect(r, 2.2f, 2.2f, p);
            p.setStyle(Paint.Style.FILL); p.setColor(0xFFFF7A6B);
            c.drawCircle(x + 12.2f, y + 51.5f, 3.6f, p);
            r.set(x + 11.2f, y + 43, x + 13.2f, y + 51); c.drawRect(r, p);
            tp.setTextSize(17); tp.setColor(Theme.sub());
            String tt = t.temp == Integer.MIN_VALUE ? "--°C" : (t.temp + "°C");
            if (t.noSignal) tt = "mất sóng";
            c.drawText(tt, x + 22, y + 54, tp);
        }
        if (banner != null) {
            r.set(30, 30, 290, 64);
            p.setColor(0xFF3A1216); c.drawRoundRect(r, 17, 17, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(Theme.RED); c.drawRoundRect(r, 17, 17, p);
            p.setStyle(Paint.Style.FILL); c.drawCircle(50, 47, 9, p);
            tp.setColor(0xFF3A1216); tp.setTextSize(14); tp.setFakeBoldText(true); tp.setTextAlign(Paint.Align.CENTER);
            c.drawText("!", 50, 52, tp); tp.setTextAlign(Paint.Align.LEFT);
            tp.setColor(0xFFFFD3D6); tp.setTextSize(17);
            c.drawText(banner, 66, 53, tp);
            tp.setFakeBoldText(false);
        }
    }

    // ---------- bảng áp suất lốp (xe nhìn chéo, số từng lốp quanh xe) ----------
    private static String fmt(float v) {
        return Float.isNaN(v) ? "--" : String.format(java.util.Locale.US, "%.2f", v).replace('.', ',');
    }

    private void drawTpmsPanel(Canvas c) {
        long now = SystemClock.uptimeMillis();
        boolean blink = (now / 500) % 2 == 0;
        float s = Math.min(getWidth() / W, getHeight() / H);
        c.save();
        c.translate((getWidth() - W * s) / 2f, (getHeight() - H * s) / 2f);
        c.scale(s, s);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Theme.panel()); c.drawRect(-40, -40, W + 40, H + 40, p);

        // bầu trời phía trên xe: đêm có sao lấp lánh, ngày trời xanh nhạt
        drawSky(c, now);

        // xe: ảnh thật nếu có file car_i10.png, không thì hình vẽ dự phòng
        loadCarImg();
        c.save();
        c.translate(0, 6);
        p.setStyle(Paint.Style.FILL);
        if (carImg != null) {
            float bw = 210, bh = 130, cb = 268;
            float k = Math.min(bw / carImg.getWidth(), bh / carImg.getHeight());
            float w = carImg.getWidth() * k, h = carImg.getHeight() * k;
            carDst.set(W / 2 - w / 2, cb - h, W / 2 + w / 2, cb); // xe nằm giữa khung
            p.setStyle(Paint.Style.FILL);
            p.setColor(Theme.day ? 0x14000000 : 0x73000000);
            r.set(carDst.left - 6, cb - 12, carDst.right + 6, cb + 12); c.drawOval(r, p);
            if (!Theme.day) groundLight(c, carDst.left + w * 0.22f, cb + 4, w * 0.5f, 18);
            bp.setAlpha(255);
            bp.setColorFilter(Theme.day ? null : NIGHT_DIM);
            c.drawBitmap(carImg, null, carDst, bp);
            if (wheelImg != null) {
                long tn = SystemClock.uptimeMillis();
                if (speedKmh > 1) {
                    float dt = wheelLast == 0 ? 0 : Math.min(0.1f, (tn - wheelLast) / 1000f);
                    wheelAng = (wheelAng - dt * Math.min(540f, speedKmh * 8f)) % 360f; // quay ngược chiều kim đồng hồ = xe tiến
                    wheelLast = tn;
                } else wheelLast = 0;
                c.save();
                c.translate(carDst.left, carDst.top);
                c.scale(w / carImg.getWidth(), w / carImg.getWidth());
                spinWheel(c, WHEEL_FRONT);
                spinWheel(c, WHEEL_REAR);
                c.restore();
            }
            bp.setColorFilter(null);
            if (!Theme.day) {
                // ban đêm: đèn pha, đèn sương mù sáng lên (vị trí theo ảnh car_i10.png)
                float L = carDst.left, T = carDst.top;
                glow(c, L + w * 0.447f, T + h * 0.47f, w * 0.12f, 255);
                glow(c, L + w * 0.068f, T + h * 0.47f, w * 0.08f, 235);
                glow(c, L + w * 0.465f, T + h * 0.80f, w * 0.05f, 210);
                glow(c, L + w * 0.015f, T + h * 0.77f, w * 0.04f, 190);
            }
            if (isLow(0) || isLow(1) || isLow(2)) {
                p.setColor(blink ? 0x80FF4D57 : 0x33FF4D57);
                // vị trí bánh theo ảnh: trước trái (gần) ~60% ngang, sau trái (gần) ~96%, trước phải (xa) ~10%
                if (isLow(0)) { r.set(carDst.left + w * 0.50f, cb - h * 0.42f, carDst.left + w * 0.72f, cb + 6); c.drawOval(r, p); }
                if (isLow(2)) { r.set(carDst.left + w * 0.87f, cb - h * 0.36f, carDst.left + w * 1.0f, cb + 4); c.drawOval(r, p); }
                if (isLow(1)) { r.set(carDst.left + w * 0.02f, cb - h * 0.18f, carDst.left + w * 0.19f, cb + 3); c.drawOval(r, p); }
            }
        } else {
            drawVectorCar3q(c, blink);
        }
        c.restore();

        // số từng lốp đặt sát bánh, như màn xe đời mới:
        // trước-phải (xa) góc trên-trái, sau-phải (xa) phía trên nóc, trước-trái (gần) dưới bánh trước, sau-trái (gần) dưới-phải bánh sau
        tireLabel(c, 1, 8, 140, blink);
        tireLabel(c, 3, 140, 96, blink);
        tireLabel(c, 0, 150, 282, blink);
        tireLabel(c, 2, 244, 272, blink);

        String banner = null;
        for (int i = 0; i < 4 && banner == null; i++)
            if (isLow(i)) banner = TIRE_NAMES[i] + (tires[i].leak ? " xì hơi" : " non hơi");
        if (banner != null) {
            r.set(30, 356, 290, 384);
            p.setColor(0xFF3A1216); c.drawRoundRect(r, 16, 16, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(Theme.RED); c.drawRoundRect(r, 16, 16, p);
            p.setStyle(Paint.Style.FILL);
            tp.setColor(0xFFFFD3D6); tp.setTextSize(16); tp.setFakeBoldText(true); tp.setTextAlign(Paint.Align.CENTER);
            c.drawText("! " + banner, W / 2, 375, tp);
            tp.setFakeBoldText(false); tp.setTextAlign(Paint.Align.LEFT);
        }
        c.restore();
        if (speedKmh > 1 && wheelImg != null) next(33); // xe chạy: bánh quay
        else if (anyLow()) next(500); // chỉ nhấp nháy khi có lốp non; bình thường đứng yên
        else next(Theme.day ? 120 : 400); // mây trôi / sao lấp lánh
    }

    /** Quầng sáng tròn màu vàng ấm, đậm ở tâm, mờ dần ra ngoài. */
    private void glow(Canvas c, float x, float y, float rad, int a) {
        gp.setShader(new RadialGradient(x, y, rad,
                new int[]{(a << 24) | 0xFFF8E6, ((a * 2 / 5) << 24) | 0xFFE6B4, 0x00FFE6B4},
                new float[]{0f, 0.3f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, rad, gp);
    }

    /** Vệt đèn chiếu xuống mặt đường phía trước xe (hình elip dẹt). */
    private void groundLight(Canvas c, float x, float y, float rx, float ry) {
        c.save();
        c.scale(1f, ry / rx, x, y);
        gp.setShader(new RadialGradient(x, y, rx,
                new int[]{0x80FFE9B8, 0x33FFE2A8, 0x00FFE2A8}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, rx, gp);
        c.restore();
    }

    private void loadCarImg() {
        if (carImgTried) return;
        carImgTried = true;
        try {
            java.io.InputStream in = getContext().getAssets().open("car_i10.png");
            carImg = BitmapFactory.decodeStream(in);
            in.close();
        } catch (Exception ignored) { carImg = null; }
        try {
            java.io.InputStream in = getContext().getAssets().open("wheel_i10.png");
            wheelImg = BitmapFactory.decodeStream(in);
            in.close();
        } catch (Exception ignored) { wheelImg = null; }
    }

    private void spinWheel(Canvas c, float[] w) {
        wm.setValues(new float[]{w[2] / WR, w[4] / WR, w[0], w[3] / WR, w[5] / WR, w[1], 0, 0, 1});
        c.save();
        c.concat(wm);
        c.rotate(wheelAng);
        bp.setAlpha(255);
        c.drawBitmap(wheelImg, -WR, -WR, bp);
        c.restore();
    }

    /** Hình vẽ dự phòng khi chưa có ảnh xe thật. */
    private void drawVectorCar3q(Canvas c, boolean blink) {
        p.setColor(0xFF0B0D10); r.set(87, 250, 113, 290); c.drawOval(r, p); r.set(213, 245, 235, 279); c.drawOval(r, p);
        p.setColor(Theme.b1); c.drawPath(pBody, p);
        p.setColor(Theme.b2); c.drawPath(pLower, p);
        p.setColor(Theme.b3); c.drawPath(pRoofHl, p);
        p.setColor(0xFF11151B); c.drawPath(pWin1, p); c.drawPath(pWin2, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(1.6f); p.setColor(Theme.alpha(Theme.b2, 0.9f)); c.drawLine(200, 216, 200, 268, p);
        p.setStrokeWidth(3f); c.drawLine(176, 232, 192, 232, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Theme.b2); c.drawPath(pMirror, p);
        p.setColor(0xFFEAEEF3); c.drawPath(pHead, p);
        p.setColor(0xFF2A2E34); c.drawPath(pGrille, p);
        p.setColor(braking ? 0xFFFF3340 : 0xFFC8323A); c.drawPath(pTail, p);
        wheel(c, 106, 272, 24, 29, isLow(0), blink);
        wheel(c, 236, 268, 22, 27, isLow(2), blink);
    }

    // ---------- bầu trời ----------
    private final Paint sky = new Paint();
    private boolean skyDay = true;
    private static final float SKY_H = 210;
    private float[] stars;

    private void drawSky(Canvas c, long now) {
        boolean d = Theme.day;
        if (sky.getShader() == null || skyDay != d) {
            skyDay = d;
            sky.setShader(new android.graphics.LinearGradient(0, 0, 0, SKY_H,
                    d ? new int[]{0xFFBFDDF2, 0xFFE4F0F8, Theme.panel()} : new int[]{0xFF0B1230, 0xFF141B33, Theme.panel()},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        }
        c.drawRect(-40, -40, W + 40, SKY_H, sky);
        if (d) { drawDaySky(c, now); return; }
        if (stars == null) {
            java.util.Random rnd = new java.util.Random(7);
            stars = new float[70 * 4];
            for (int i = 0; i < 70; i++) {
                stars[i * 4] = rnd.nextFloat() * W;
                float yy = (float) Math.pow(rnd.nextFloat(), 1.6) * (SKY_H - 40);
                stars[i * 4 + 1] = yy;
                stars[i * 4 + 2] = 0.5f + rnd.nextFloat() * (rnd.nextFloat() < 0.12f ? 1.3f : 0.6f);
                stars[i * 4 + 3] = rnd.nextFloat() * 6.28f;
            }
        }
        p.setStyle(Paint.Style.FILL);
        float tt = now / 1000f;
        for (int i = 0; i < 70; i++) {
            float x = stars[i * 4], y = stars[i * 4 + 1], rad = stars[i * 4 + 2], ph = stars[i * 4 + 3];
            float fade = 1f - y / (SKY_H - 30);
            float tw = 0.55f + 0.45f * (float) Math.sin(tt * (1.2f + (i % 5) * 0.35f) + ph);
            p.setColor(Theme.alpha(0xFFFFFFFF, Math.max(0, Math.min(1, fade * tw))));
            c.drawCircle(x, y, rad, p);
        }
    }

    // ban ngày: mặt trời góc phải có quầng, mây trắng trôi chậm sang trái
    private Bitmap[] clouds;
    private static final float[][] CLOUD = { // x gốc, y, tỉ lệ, tốc độ (đv/giây), loại
            {40, 34, 1.0f, 3.2f, 0}, {190, 70, 0.7f, 2.1f, 1}, {280, 22, 0.55f, 1.5f, 0}, {110, 112, 0.6f, 2.6f, 1}};

    private void drawDaySky(Canvas c, long now) {
        float sx = 272, sy = 46;
        gp.setShader(new RadialGradient(sx, sy, 60, new int[]{0x99FFF4C8, 0x33FFF1C0, 0x00FFF1C0}, new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(sx, sy, 60, gp);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFF3C4); c.drawCircle(sx, sy, 15, p);
        p.setColor(0xFFFFE58A); c.drawCircle(sx, sy, 12.5f, p);
        if (clouds == null) {
            clouds = new Bitmap[2];
            for (int k = 0; k < 2; k++) {
                Bitmap b = Bitmap.createBitmap(240, 96, Bitmap.Config.ARGB_8888);
                Canvas cc = new Canvas(b);
                Paint cp = new Paint(Paint.ANTI_ALIAS_FLAG);
                cc.scale(3, 3);
                cp.setColor(0x33A9C4D8); // bóng dưới mây
                RectF rr = new RectF(6, 22, 74, 31); cc.drawRoundRect(rr, 5, 5, cp);
                cp.setColor(0xF2FFFFFF);
                if (k == 0) {
                    rr.set(6, 16, 74, 29); cc.drawRoundRect(rr, 7, 7, cp);
                    cc.drawCircle(26, 15, 11, cp); cc.drawCircle(44, 11, 13, cp); cc.drawCircle(60, 17, 8, cp);
                } else {
                    rr.set(10, 18, 66, 29); cc.drawRoundRect(rr, 6, 6, cp);
                    cc.drawCircle(28, 16, 9, cp); cc.drawCircle(44, 14, 10, cp);
                }
                clouds[k] = b;
            }
        }
        float tt = now / 1000f;
        bp.setAlpha(255);
        for (float[] cl : CLOUD) {
            float w = 80 * cl[2], hh = 32 * cl[2];
            float span = W + w + 20;
            float x = cl[0] - tt * cl[3];
            x = ((x % span) + span) % span - w; // trôi sang trái, ra khỏi khung thì quay lại bên phải
            r.set(x, cl[1], x + w, cl[1] + hh);
            c.drawBitmap(clouds[(int) cl[4]], null, r, bp);
        }
    }

    private void header(Canvas c, float x, String cap, float v, boolean right) {
        Paint.Align al = right ? Paint.Align.RIGHT : Paint.Align.LEFT;
        tp.setTextAlign(al);
        tp.setFakeBoldText(true); tp.setTextSize(24); tp.setColor(Theme.text());
        String num = fmt(v);
        float nw = tp.measureText(num);
        if (right) {
            c.drawText(num, x - 34, 36, tp);
            tp.setFakeBoldText(false); tp.setTextSize(13); tp.setColor(Theme.sub()); tp.setTextAlign(Paint.Align.LEFT);
            c.drawText("bar", x - 30, 36, tp);
        } else {
            c.drawText(num, x, 36, tp);
            tp.setFakeBoldText(false); tp.setTextSize(13); tp.setColor(Theme.sub());
            c.drawText("bar", x + nw + 4, 36, tp);
        }
        tp.setTextAlign(al);
        tp.setTextSize(11); tp.setColor(Theme.sub());
        c.drawText(cap, x, 58, tp);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.6f); p.setColor(Theme.sub());
        c.drawLine(right ? x - 130 : x, 44, right ? x : x + 130, 44, p);
        p.setStyle(Paint.Style.FILL);
        tp.setTextAlign(Paint.Align.LEFT);
    }

    private void wheel(Canvas c, float cx, float cy, float rx, float ry, boolean low, boolean blink) {
        p.setStyle(Paint.Style.FILL);
        if (low) { p.setColor(blink ? 0x80FF4D57 : 0x33FF4D57); r.set(cx - rx - 6, cy - ry - 6, cx + rx + 6, cy + ry + 6); c.drawOval(r, p); }
        p.setColor(0xFF15181D); r.set(cx - rx, cy - ry, cx + rx, cy + ry); c.drawOval(r, p);
        p.setColor(0xFF9AA4B2); r.set(cx - rx * 0.62f, cy - ry * 0.62f, cx + rx * 0.62f, cy + ry * 0.62f); c.drawOval(r, p);
        p.setColor(0xFF3A4250); r.set(cx - rx * 0.25f, cy - ry * 0.27f, cx + rx * 0.25f, cy + ry * 0.27f); c.drawOval(r, p);
    }

    /** Một ô thông số lốp gọn (rộng ~76, cao ~58): thanh pin dọc bên trái, nhiệt độ, áp suất lớn, chữ bar bên dưới. */
    private void tireLabel(Canvas c, int i, float x, float y, boolean blink) {
        Tire t = tires[i];
        boolean low = isLow(i);
        p.setStyle(Paint.Style.FILL);
        float bh = t.lowBatt ? 12 : 40;
        p.setColor(Theme.panel2()); r.set(x, y + 4, x + 4, y + 44); c.drawRoundRect(r, 2, 2, p);
        p.setColor(t.lowBatt ? Theme.RED : Theme.BATT); r.set(x, y + 44 - bh, x + 4, y + 44); c.drawRoundRect(r, 2, 2, p);

        float tx = x + 11;
        tp.setTextAlign(Paint.Align.LEFT);
        tp.setFakeBoldText(false); tp.setTextSize(13); tp.setColor(Theme.sub());
        String tt = t.noSignal ? "mất sóng" : (t.temp == Integer.MIN_VALUE ? "--°C" : t.temp + "°C");
        c.drawText(tt, tx, y + 13, tp);
        if (!t.noSignal) thermo(c, tx + tp.measureText(tt) + 5, y + 2, t.temp != Integer.MIN_VALUE && t.temp >= 70);

        tp.setFakeBoldText(true); tp.setTextSize(25);
        // số cũ (chưa nhận lại từ cảm biến trong 20 phút) vẽ mờ đi
        boolean stale = !Float.isNaN(t.bar) && (t.lastUpdate == 0 || System.currentTimeMillis() - t.lastUpdate > 20 * 60000L);
        int col = low ? (blink ? Theme.RED : Theme.alpha(Theme.RED, 0.45f)) : Theme.text();
        tp.setColor(stale && !low ? Theme.alpha(col, 0.45f) : col);
        c.drawText(fmt(t.bar), tx, y + 38, tp);
        tp.setFakeBoldText(false); tp.setTextSize(11); tp.setColor(Theme.sub());
        c.drawText("bar", tx, y + 51, tp);
    }

    /** Nhiệt kế nhỏ màu đỏ (rộng ~6, cao ~13): bầu tròn dưới, ống trên. */
    private void thermo(Canvas c, float x, float y, boolean hot) {
        int col = Theme.RED; // luôn đỏ; lốp nóng thì vạch thuỷ ngân dâng cao
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.2f); p.setColor(col);
        r.set(x + 1.2f, y, x + 4.8f, y + 9.5f); c.drawRoundRect(r, 1.8f, 1.8f, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(x + 3, y + 10.5f, 2.9f, p);
        r.set(x + 2.3f, y + (hot ? 2.5f : 5.5f), x + 3.7f, y + 10); c.drawRect(r, p);
    }

    public boolean anyLow() {
        for (int i = 0; i < 4; i++) if (isLow(i)) return true;
        return false;
    }
}
