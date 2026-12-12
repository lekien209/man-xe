package com.daica.carhud;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.MotionEvent;

/** Ô nhạc Bluetooth. Hệ toạ độ 318x264. */
public class MusicView extends AnimView {
    public interface Actions { void onPrev(); void onPlayPause(); void onNext(); void onNeedPermission(); void onVolume(boolean up); void onOpenBt(); }

    private static final float W = 318, H = 264;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path tri = new Path();

    public MusicController mc;
    public Actions actions;
    public boolean btConnected = false;
    public boolean perm = false; // đã cấp quyền đọc thông báo (MainActivity cập nhật khi onResume)
    private int pressed = -1;

    public MusicView(Context c, AttributeSet a) { super(c, a); }

    @Override
    protected void onDraw(Canvas c) {
        c.save();
        c.scale(getWidth() / W, getHeight() / H);
        p.setStyle(Paint.Style.FILL);
        r.set(0, 0, W, H);
        p.setColor(Theme.panel());
        c.drawRoundRect(r, 16, 16, p);
        boolean active = mc != null && (mc.audioActive || mc.playing);

        // tiêu đề
        btIcon(c, 26, 26, btConnected ? Theme.accent() : Theme.sub());
        tp.setTextSize(14); tp.setColor(Theme.sub()); tp.setFakeBoldText(false);
        c.drawText(btConnected ? "Bluetooth từ iPhone" : "Bluetooth chưa nối", 38, 31, tp);

        // ảnh bìa (hoặc nốt nhạc)
        r.set(20, 46, 104, 130);
        p.setColor(Theme.panel2());
        c.drawRoundRect(r, 12, 12, p);
        Bitmap art = mc == null ? null : mc.art;
        if (art != null && !art.isRecycled()) {
            c.save(); c.clipRect(r); c.drawBitmap(art, null, r, p); c.restore();
        } else {
            c.save(); c.translate(62, 88); c.scale(0.8f, 0.8f); noteIcon(c, 0, 0, Theme.accent()); c.restore();
        }

        // tên bài
        boolean noName = mc == null || mc.title.length() == 0;
        String title = !noName ? mc.title : (active ? "Đang phát nhạc" : "Chưa phát nhạc");
        String artist = mc == null ? "" : mc.artist;
        if (noName) artist = active ? "Nhạc Bluetooth" : "Chạm để mở nhạc Bluetooth";
        if (!perm && noName) artist = "Chạm để cho phép đọc tên bài";
        float tx = 118, avail = W - tx - 16;
        tp.setTextSize(19); tp.setFakeBoldText(true); tp.setColor(Theme.text());
        c.drawText(TextUtils.ellipsize(title, tp, avail, TextUtils.TruncateAt.END).toString(), tx, 70, tp);
        tp.setTextSize(14); tp.setFakeBoldText(false); tp.setColor(Theme.sub());
        c.drawText(TextUtils.ellipsize(artist, tp, avail, TextUtils.TruncateAt.END).toString(), tx, 92, tp);

        // cột sóng nhạc: nhảy khi loa có tiếng, nằm im khi dừng
        float t = android.os.SystemClock.uptimeMillis() / 1000f;
        int nb = 16;
        float bw = (avail - (nb - 1) * 3) / nb;
        p.setColor(active ? Theme.accent() : Theme.alpha(Theme.sub(), 0.4f));
        for (int i = 0; i < nb; i++) {
            float hgt = 3;
            if (active) {
                double v = 0.5 + 0.25 * Math.sin(t * (5.1 + i * 0.7) + i * 1.3) + 0.25 * Math.sin(t * (3.3 + (i % 4) * 1.1) + i * 0.4);
                float env = 1f - Math.abs(i - nb * 0.35f) / nb; // dồn cao ở dải trầm
                hgt = 3 + (float) v * 26 * (0.45f + env);
            }
            float x0 = tx + i * (bw + 3);
            r.set(x0, 130 - hgt, x0 + bw, 130); c.drawRoundRect(r, 1.5f, 1.5f, p);
        }

        // hàng giữa: tiến trình bài (nếu màn gửi) hoặc âm lượng
        long dur = mc == null ? 0 : mc.duration;
        if (dur > 0) {
            long pos = mc.currentPos();
            float f = pos / (float) dur;
            r.set(20, 156, W - 20, 160); p.setColor(Theme.panel2()); c.drawRoundRect(r, 2, 2, p);
            r.set(20, 156, 20 + (W - 40) * f, 160); p.setColor(Theme.accent()); c.drawRoundRect(r, 2, 2, p);
            tp.setTextSize(12); tp.setColor(Theme.sub());
            c.drawText(fmt(pos), 20, 178, tp);
            String d = fmt(dur); c.drawText(d, W - 20 - tp.measureText(d), 178, tp);
        } else {
            int vol = mc == null ? 0 : mc.volume(), vmax = mc == null ? 1 : Math.max(1, mc.volumeMax());
            tp.setTextSize(22); tp.setColor(pressed == 4 ? Theme.accent() : Theme.text()); tp.setTextAlign(Paint.Align.CENTER);
            c.drawText("−", 34, 175, tp);
            tp.setColor(pressed == 5 ? Theme.accent() : Theme.text());
            c.drawText("+", W - 34, 175, tp);
            tp.setTextAlign(Paint.Align.LEFT);
            float bx0 = 58, bx1 = W - 58;
            r.set(bx0, 165, bx1, 171); p.setColor(Theme.panel2()); c.drawRoundRect(r, 3, 3, p);
            float f = vol / (float) vmax;
            r.set(bx0, 165, bx0 + (bx1 - bx0) * f, 171); p.setColor(Theme.accent()); c.drawRoundRect(r, 3, 3, p);
            tp.setTextSize(11); tp.setColor(Theme.sub());
            String vl = "Âm lượng " + vol;
            c.drawText(vl, (bx0 + bx1) / 2 - tp.measureText(vl) / 2, 190, tp);
        }

        // nút to
        boolean playing = mc != null && mc.playing;
        if (pressed == 0) { p.setColor(Theme.panel2()); c.drawCircle(84, 232, 26, p); }
        if (pressed == 2) { p.setColor(Theme.panel2()); c.drawCircle(234, 232, 26, p); }
        c.save(); c.scale(1.3f, 1.3f, 84, 232); skip(c, 84, 232, true, Theme.text()); c.restore();
        c.save(); c.scale(1.3f, 1.3f, 234, 232); skip(c, 234, 232, false, Theme.text()); c.restore();
        p.setColor(pressed == 1 ? Theme.alpha(Theme.accent(), 0.75f) : Theme.accent());
        c.drawCircle(159, 232, 29, p);
        p.setColor(Theme.onAccent());
        if (playing) {
            r.set(149, 220, 155, 244); c.drawRoundRect(r, 2, 2, p);
            r.set(163, 220, 169, 244); c.drawRoundRect(r, 2, 2, p);
        } else {
            tri.reset(); tri.moveTo(151, 218); tri.lineTo(173, 232); tri.lineTo(151, 246); tri.close();
            c.drawPath(tri, p);
        }
        c.restore();
        next(active ? 66 : (dur > 0 ? 1000 : 5000));
    }

    private void skip(Canvas c, float x, float y, boolean back, int col) {
        p.setColor(col);
        float d = back ? -1 : 1;
        tri.reset();
        tri.moveTo(x - 8 * d, y - 9); tri.lineTo(x + 4 * d, y); tri.lineTo(x - 8 * d, y + 9); tri.close();
        c.drawPath(tri, p);
        r.set(Math.min(x + 4 * d, x + 7 * d), y - 9, Math.max(x + 4 * d, x + 7 * d), y + 9);
        c.drawRect(r, p);
    }

    private void btIcon(Canvas c, float x, float y, int col) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.6f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(col);
        tri.reset();
        tri.moveTo(x - 4, y - 3); tri.lineTo(x + 4, y + 4); tri.lineTo(x, y + 8); tri.lineTo(x, y - 8);
        tri.lineTo(x + 4, y - 4); tri.lineTo(x - 4, y + 3);
        c.drawPath(tri, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void noteIcon(Canvas c, float x, float y, int col) {
        p.setColor(col);
        c.drawCircle(x - 10, y + 14, 8, p);
        c.drawCircle(x + 14, y + 8, 8, p);
        r.set(x - 4, y - 18, x, y + 14); c.drawRect(r, p);
        r.set(x + 20, y - 24, x + 24, y + 8); c.drawRect(r, p);
        tri.reset(); tri.moveTo(x - 4, y - 18); tri.lineTo(x + 24, y - 24); tri.lineTo(x + 24, y - 16); tri.lineTo(x - 4, y - 10); tri.close();
        c.drawPath(tri, p);
    }

    private static String fmt(long ms) {
        long s = ms / 1000;
        long m = s / 60;
        s %= 60;
        return m + ":" + (s < 10 ? "0" + s : String.valueOf(s));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX() * W / getWidth(), y = e.getY() * H / getHeight();
        int hit;
        if (y > 202) {
            if (x < 122) hit = 0; else if (x < 196) hit = 1; else hit = 2;
        } else if (y > 145 && (mc == null || mc.duration <= 0)) {
            hit = x < W / 2 ? 4 : 5; // nửa trái giảm, nửa phải tăng âm lượng
        } else hit = 3;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = hit == 3 ? -1 : hit;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                pressed = -1;
                invalidate();
                playSoundEffect(android.view.SoundEffectConstants.CLICK);
                if (actions != null) {
                    if (hit == 0) actions.onPrev();
                    else if (hit == 1) actions.onPlayPause();
                    else if (hit == 2) actions.onNext();
                    else if (hit == 4) actions.onVolume(false);
                    else if (hit == 5) actions.onVolume(true);
                    else if (!perm) actions.onNeedPermission();
                    else actions.onOpenBt();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressed = -1;
                invalidate();
                return true;
        }
        return true;
    }
}
