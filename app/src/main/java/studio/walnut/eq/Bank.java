package studio.walnut.eq;
import android.view.*;
import android.graphics.*;
import android.os.*;
import static studio.walnut.eq.Tone.*;
import static studio.walnut.eq.Main.*;
import java.util.*;

final class Bank extends View {
    final Main main;
    final Paint p = new Paint(3);
    final Path path = new Path();
    final float density;
    final float[] now = new float[N], target = new float[N], origin = new float[N];
    float[] base;
    boolean live, init;
    int drag = -1;
    long stamp;
    float downY, initial, span = 4, startScale;
    final String[] numbers = new String[121];
    String number(float v) {
        int i = Math.max(0, Math.min(120, 60 + Math.round(v * 10)));
        if (numbers[i] == null)
            numbers[i] = format((i - 60) * .1f);
        return numbers[i];
    }
    Bank(Main m) {
        super(m);
        main = m;
        density = getResources().getDisplayMetrics().density;
        setFocusable(true);
        setContentDescription("10 полос эквалайзера. Нажмите для точной настройки.");
        setOnClickListener(v -> m.fine(0));
    }
    void plot(float[] v, float[] b, boolean signal) {
        if (Arrays.equals(target, v) && Arrays.equals(base, b) && live == signal)
            return;
        base = b;
        live = signal;
        stamp = SystemClock.uptimeMillis();
        for (int i = 0; i < N; i++) {
            origin[i] = init ? now[i] : v[i];
            target[i] = v[i];
        }
        float max = 0;
        for (int i = 0; i < N; i++) max = Math.max(max, Math.max(Math.abs(b[i]), Math.abs(v[i])));
        if (max > 4)
            span = 6;
        else if (max < 3.6f || !live)
            span = 4;
        init = true;
        invalidate();
    }
    float d(float v) {
        return density * v;
    }
    float x(int i) {
        return (i + .5f) * getWidth() / N;
    }
    float unit() {
        return (getHeight() - d(62)) / (2 * span);
    }
    float y(float v) {
        return getHeight() * .5f - unit() * v;
    }
    void line(Canvas c, int color, float w, float x, float y, float a, float b) {
        p.setColor(color);
        p.setStrokeWidth(d(w));
        c.drawLine(x, y, a, b, p);
    }
    @Override
    protected void onDraw(Canvas c) {
        if (base == null)
            return;
        float t = Math.min(1, (SystemClock.uptimeMillis() - stamp) / (drag >= 0 ? 32f : live ? 86f : 200f));
        if (!android.animation.ValueAnimator.areAnimatorsEnabled())
            t = 1;
        t = t * t * (3 - 2 * t);
        for (int i = 0; i < N; i++) now[i] = origin[i] + (target[i] - origin[i]) * t;
        int color = live ? MINT : GOLD;
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setTextAlign(Paint.Align.CENTER);
        float step = getWidth() / (float) N;
        float font = Math.min(d(11), step * .35f);
        for (float j = -span; j <= span; j += span / 2)
            line(c, j == 0 ? 0xff53514d : 0xff2b2d2e, j == 0 ? 1 : .7f, d(3), y(j), getWidth() - d(3), y(j));
        path.reset();
        path.moveTo(x(0), y(now[0]));
        for (int i = 1; i < N; i++)
            path.cubicTo(step * i, y(now[i - 1]), step * i, y(now[i]), x(i), y(now[i]));
        Path fill = new Path(path);
        fill.lineTo(x(N - 1), y(-span));
        fill.lineTo(x(0), y(-span));
        fill.close();
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, y(3), 0, y(-span), color & 0xffffff | 0x29000000, color & 0xffffff,
                Shader.TileMode.CLAMP));
        c.drawPath(fill, p);
        p.setShader(null);
        for (int i = 0; i < N; i++) {
            float x = x(i);
            line(c, 0xff3d4041, 3, x, y(span), x, y(-span));
            line(c, 0xff777675, 1, x - d(3), y(0), x + d(3), y(0));
            if (live)
                line(c, GOLD, 2.2f, x - d(10), y(base[i]), x + d(10), y(base[i]));
            line(c, color, 2.6f, x, y(live ? base[i] : 0), x, y(now[i]));
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(d(1.7f));
        p.setColor(color);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < N; i++) {
            float x = x(i), y = y(now[i]);
            p.setColor(0xff17191b);
            c.drawCircle(x, y, d(8), p);
            p.setColor(color);
            c.drawCircle(x, y, d(i == drag ? 8 : 6.4f), p);
            p.setColor(0xff212324);
            c.drawCircle(x, y, d(2.4f), p);
            p.setTextSize(font);
            p.setColor(i == drag ? WHITE : color);
            p.setFakeBoldText(true);
            c.drawText(number(now[i]), x, d(15), p);
            p.setFakeBoldText(false);
            p.setColor(i == drag ? WHITE : MUTED);
            c.drawText(LABEL[i], x, getHeight() - d(5), p);
        }
        if (t < 1)
            postInvalidateOnAnimation();
    }
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int i = Math.max(0, Math.min(N - 1, (int) (N * e.getX() / getWidth())));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                drag = i;
                downY = e.getY();
                initial = base[i];
                startScale = unit();
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (drag >= 0 && Math.abs(e.getY() - downY) > d(3))
                    main.adjust(drag, tenth(clip(initial + (downY - e.getY()) / startScale, -6, 6)));
                return true;
            case MotionEvent.ACTION_UP:
                if (drag >= 0 && Math.abs(e.getY() - downY) < d(4))
                    main.fine(drag);
            case MotionEvent.ACTION_CANCEL:
                drag = -1;
                getParent().requestDisallowInterceptTouchEvent(false);
                main.refresh();
                invalidate();
                return true;
        }
        return true;
    }
}
