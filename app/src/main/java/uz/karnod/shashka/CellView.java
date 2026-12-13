package uz.karnod.shashka;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** One square of the board with its piece. */
class CellView extends View {
    final int square;
    private int piece;
    private boolean chosen, target, movable, doomed, last;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path crown = new Path();

    CellView(Context context, int square) {
        super(context);
        this.square = square;
        setFocusable(true);
    }

    void set(int piece, boolean chosen, boolean target, boolean movable, boolean doomed, boolean last) {
        this.piece = piece;
        this.chosen = chosen;
        this.target = target;
        this.movable = movable;
        this.doomed = doomed;
        this.last = last;
        invalidate();
    }

    @Override
    public void setSelected(boolean selected) {
        super.setSelected(selected);
        invalidate();
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.Button";
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float s = getWidth(), c = s / 2;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Game.dark(square) ? Color.rgb(125, 76, 42) : Color.rgb(238, 212, 170));
        canvas.drawRect(0, 0, s, s, paint);
        if (last) {
            paint.setColor(Color.argb(90, 255, 210, 60));
            canvas.drawRect(0, 0, s, s, paint);
        }
        if (chosen) {
            paint.setColor(Color.argb(170, 40, 190, 230));
            canvas.drawRect(0, 0, s, s, paint);
        }
        if (piece != 0) drawPiece(canvas, s, c);
        if (movable) ring(canvas, s, Color.rgb(90, 220, 120), 0.045f, 0.46f);
        if (doomed) ring(canvas, s, Color.rgb(230, 60, 50), 0.08f, 0.40f);
        if (target) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(90, 220, 120));
            canvas.drawCircle(c, c, s * 0.17f, paint);
        }
        if (isSelected()) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(s * 0.12f);
            paint.setColor(Color.YELLOW);
            canvas.drawRect(s * 0.06f, s * 0.06f, s * 0.94f, s * 0.94f, paint);
        }
    }

    private void ring(Canvas canvas, float s, int color, float width, float radius) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(s * width);
        paint.setColor(color);
        canvas.drawCircle(s / 2, s / 2, s * radius, paint);
    }

    private void drawPiece(Canvas canvas, float s, float c) {
        boolean white = piece > 0;
        float r = s * 0.40f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(100, 0, 0, 0));
        canvas.drawCircle(c + s * 0.03f, c + s * 0.05f, r, paint);
        paint.setShader(new RadialGradient(c - r * 0.35f, c - r * 0.4f, r * 1.6f,
                white ? Color.WHITE : Color.rgb(105, 105, 115),
                white ? Color.rgb(196, 176, 140) : Color.rgb(8, 8, 12), Shader.TileMode.CLAMP));
        canvas.drawCircle(c, c, r, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(s * 0.025f);
        paint.setColor(white ? Color.rgb(160, 138, 100) : Color.rgb(140, 140, 150));
        canvas.drawCircle(c, c, r * 0.72f, paint);
        if (Math.abs(piece) == 2) {
            float w = r * 0.55f;
            crown.reset();
            crown.moveTo(c - w, c + w * 0.6f);
            crown.lineTo(c - w, c - w * 0.6f);
            crown.lineTo(c - w * 0.5f, c);
            crown.lineTo(c, c - w * 0.8f);
            crown.lineTo(c + w * 0.5f, c);
            crown.lineTo(c + w, c - w * 0.6f);
            crown.lineTo(c + w, c + w * 0.6f);
            crown.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(240, 180, 30));
            canvas.drawPath(crown, paint);
        }
    }
}
